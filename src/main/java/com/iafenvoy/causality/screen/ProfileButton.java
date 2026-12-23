package com.iafenvoy.causality.screen;

import com.iafenvoy.causality.Causality;
import com.iafenvoy.causality.config.CausalitySettings;
import com.iafenvoy.causality.data.ProfileDefinition;
import com.iafenvoy.causality.registry.CausalityResourceKeys;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.core.Registry;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Selection belongs to one creation form and survives resizing and data-pack selection.
 */
public final class ProfileButton {
    private static final Map<WorldCreationUiState, Identifier> PICKS = new WeakHashMap<>();

    private ProfileButton() {
    }

    private static List<Identifier> available(WorldCreationUiState state) {
        Registry<ProfileDefinition> registry = state.getSettings().worldgenLoadContext().lookupOrThrow(CausalityResourceKeys.PROFILE);
        return registry.keySet().stream().sorted(Comparator.comparing(Identifier::toString)).toList();
    }

    private static Identifier resolve(WorldCreationUiState state, List<Identifier> ids) {
        Identifier selected = PICKS.get(state);
        if (selected != null && ids.contains(selected)) return selected;
        PICKS.remove(state);
        Identifier configured = Identifier.tryParse(CausalitySettings.SERVER.content.profile.getValue());
        if (configured != null && ids.contains(configured)) return configured;
        Identifier fallback = Causality.id("default");
        return ids.contains(fallback) || ids.isEmpty() ? fallback : ids.getFirst();
    }

    public static Identifier selected(WorldCreationUiState state) {
        return resolve(state, available(state));
    }

    public static Button create(WorldCreationUiState state) {
        Button button = Button.builder(Component.empty(), b -> {
            List<Identifier> ids = available(state);
            if (ids.size() < 2) return;
            int current = ids.indexOf(resolve(state, ids));
            PICKS.put(state, ids.get((current + 1) % ids.size()));
            update(b, state, ids);
        }).width(210).build();
        update(button, state, available(state));
        state.addListener(s -> update(button, s, available(s)));
        return button;
    }

    private static void update(Button button, WorldCreationUiState state, List<Identifier> ids) {
        Identifier id = resolve(state, ids);
        Component name = CausalityResourceKeys.profileName(id);
        button.setMessage(Component.translatable("causality.create.profile", name));
        button.active = ids.size() > 1;
        button.setTooltip(Tooltip.create(Component.translatable(button.active ? "causality.create.choose" : "causality.create.single", id.toString())));
    }
}
