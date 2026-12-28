package com.iafenvoy.causality.data.history;

import com.iafenvoy.causality.data.DefinitionFields;
import com.iafenvoy.causality.data.calendar.WorldCalendar;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ExtraCodecs;

import java.util.*;

public record HistoryDefinition(String title, String author, int price, List<Chapter> chapters,
                                Map<Identifier, Author> authors, int loanTicks) {
    public static final Codec<HistoryDefinition> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.fieldOf("title").forGetter(HistoryDefinition::title),
            Codec.string(0, 64).fieldOf("author").forGetter(HistoryDefinition::author),
            Codec.intRange(0, 64).fieldOf("price").forGetter(HistoryDefinition::price),
            Chapter.CODEC.listOf().optionalFieldOf("chapters", List.of()).forGetter(HistoryDefinition::chapters),
            Codec.unboundedMap(Identifier.CODEC, Author.CODEC).optionalFieldOf("authors", Map.of()).forGetter(HistoryDefinition::authors),
            ExtraCodecs.NON_NEGATIVE_INT.optionalFieldOf("loan_ticks", 0).forGetter(HistoryDefinition::loanTicks)
    ).apply(i, HistoryDefinition::new));

    public Almanac resolve(String primary, WorldCalendar calendar, boolean continuous) {
        Map<String, Almanac.Author> byId = new TreeMap<>();
        byId.put(primary, new Almanac.Author(this.author, this.title, this.price, this.loanTicks));
        this.authors.forEach((id, a) -> {
            if (byId.putIfAbsent(id.toString(), new Almanac.Author(a.name, a.title, a.price, a.loanTicks)) != null)
                throw new IllegalArgumentException("Duplicate author " + id);
        });
        if (byId.size() > 64) throw new IllegalArgumentException("Maximum 64 authors");
        List<Almanac.Chapter> pages = new ArrayList<>();
        Set<Identifier> ids = new HashSet<>();
        for (Chapter chapter : this.chapters) {
            if (!ids.add(chapter.id) || chapter.choices.isEmpty())
                throw new IllegalArgumentException("Invalid chapter " + chapter.id);
            List<Almanac.Choice> choices = new ArrayList<>();
            for (Choice choice : chapter.choices) {
                if (!byId.keySet().containsAll(choice.views.keySet()))
                    throw new IllegalArgumentException("Unknown author in " + chapter.id);
                choices.add(new Almanac.Choice(choice.text, choice.signal.map(Identifier::toString).orElse(null), choice.views));
            }
            pages.add(new Almanac.Chapter(chapter.id.toString(), calendar.before(chapter.before), List.copyOf(choices)));
        }
        if ((pages.isEmpty() && !continuous) || pages.size() > 100)
            throw new IllegalArgumentException("Expected 1..100 chapters");
        pages.sort(Comparator.comparingLong(Almanac.Chapter::before).reversed().thenComparing(Almanac.Chapter::id));
        return new Almanac(this.title, this.author, this.price, List.copyOf(pages), primary, Map.copyOf(byId));
    }

    public record Author(String name, String title, int price, int loanTicks) {
        public static final Codec<Author> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.fieldOf("name").forGetter(Author::name),
                Codec.STRING.fieldOf("title").forGetter(Author::title),
                Codec.intRange(0, 64).fieldOf("price").forGetter(Author::price),
                ExtraCodecs.NON_NEGATIVE_INT.optionalFieldOf("loan_ticks", 0).forGetter(Author::loanTicks)
        ).apply(i, Author::new));
    }

    public record Chapter(Identifier id, String before, List<Choice> choices) {
        public static final Codec<Chapter> CODEC = RecordCodecBuilder.create(i -> i.group(
                Identifier.CODEC.fieldOf("id").forGetter(Chapter::id),
                DefinitionFields.DURATION.fieldOf("before").forGetter(Chapter::before),
                Choice.CODEC.listOf().fieldOf("choices").forGetter(Chapter::choices)
        ).apply(i, Chapter::new));
    }

    public record Choice(String text, Optional<Identifier> signal, Map<String, String> views) {
        public static final Codec<Choice> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.fieldOf("text").forGetter(Choice::text),
                Identifier.CODEC.optionalFieldOf("signal").forGetter(Choice::signal),
                Codec.unboundedMap(Codec.STRING, Codec.STRING).optionalFieldOf("views", Map.of()).forGetter(Choice::views)
        ).apply(i, Choice::new));
    }
}
