package com.iafenvoy.causality.command.server;

import com.iafenvoy.causality.data.history.BookIndex;
import com.iafenvoy.causality.registry.CausalityDataComponents;
import com.iafenvoy.causality.runtime.engine.Ledger;
import com.iafenvoy.causality.runtime.history.Books;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.StringJoiner;
import java.util.TreeMap;

import static com.iafenvoy.causality.command.ServerCommandManager.report;
import static com.iafenvoy.causality.runtime.engine.ServerRuntime.active;
import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

public final class BookCommand {
    private BookCommand() {
    }

    public static void register(LiteralArgumentBuilder<CommandSourceStack> root) {
        LiteralArgumentBuilder<CommandSourceStack> book = literal("book").requires(s -> s.getPlayer() != null && active() != null && active().history() != null).executes(BookCommand::catalog);
        for (boolean loan : new boolean[]{false, true}) {
            RequiredArgumentBuilder<CommandSourceStack, Integer> volume = argument("volume", IntegerArgumentType.integer(1))
                    .executes(c -> issue(c.getSource(), IdentifierArgument.getId(c, "author").toString(), IntegerArgumentType.getInteger(c, "volume"), loan));
            RequiredArgumentBuilder<CommandSourceStack, Identifier> author = argument("author", IdentifierArgument.id())
                    .suggests((c, b) -> SharedSuggestionProvider.suggest(active().history().authors().keySet(), b))
                    .executes(c -> issue(c.getSource(), IdentifierArgument.getId(c, "author").toString(), 1, loan)).then(volume);
            book.then(literal(loan ? "borrow" : "buy").executes(c -> issue(c.getSource(), active().history().primary(), 1, loan)).then(author));
        }
        book.then(literal("return").executes(BookCommand::returnBook));
        root.then(book);
        root.then(literal("refund").requires(s -> s.getPlayer() != null).executes(BookCommand::refund));
    }

    private static int issue(CommandSourceStack source, String author, int volume, boolean loan) throws CommandSyntaxException {
        return Books.buy(source.getPlayerOrException(), active().history(), Ledger.get(), author, volume, loan);
    }

    private static int catalog(CommandContext<CommandSourceStack> c) {
        StringJoiner catalog = new StringJoiner("\n");
        new TreeMap<>(active().history().authors()).forEach((id, a) -> catalog.add(id + " · " + a.title() + " / " + a.name() + " / emerald × " + a.price() + " / loan ticks: " + a.loanTicks()));
        return report(c.getSource(), catalog.toString());
    }

    private static int returnBook(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ItemStack held = c.getSource().getPlayerOrException().getMainHandItem();
        BookIndex index = held.get(CausalityDataComponents.BOOK_INDEX.get());
        if (index == null || index.expires() == Long.MAX_VALUE || !held.is(Items.BOOK)) return 0;
        held.remove(CausalityDataComponents.BOOK_INDEX.get());
        held.remove(DataComponents.CUSTOM_NAME);
        return 1;
    }

    private static int refund(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer player = c.getSource().getPlayerOrException();
        int paid = Ledger.get().withdrawRefund(player);
        player.sendSystemMessage(Component.translatable("causality.refund", paid));
        return paid;
    }
}
