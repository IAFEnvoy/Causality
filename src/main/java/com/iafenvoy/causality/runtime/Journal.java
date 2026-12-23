package com.iafenvoy.causality.runtime;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;

/**
 * Completed event blocks are immutable. Keep only the last decoded block and the unsealed tail hot.
 */
final class Journal {
    private static final int BLOCK = 128;
    private final CompoundTag data;
    private long cached = -1;
    private CompoundTag decoded;

    Journal(CompoundTag data) {
        this.data = data;
    }

    CompoundTag read(long id) {
        if (id <= 0 || id > this.data.getLongOr("sealed", 0))
            return this.data.getCompoundOrEmpty("event_" + id);
        long start = (id - 1) / BLOCK * BLOCK + 1;
        if (this.cached != start) {
            byte[] bytes = this.data.getByteArray("journal_" + start).orElseThrow(() -> new IllegalStateException("Missing event block " + start));
            try {
                this.decoded = NbtIo.readCompressed(new ByteArrayInputStream(bytes), NbtAccounter.create(64L << 20));
                this.cached = start;
            } catch (IOException e) {
                throw new UncheckedIOException("Event block " + start, e);
            }
        }
        return this.decoded.getCompound("event_" + id).orElseThrow(() -> new IllegalStateException("Missing event " + id));
    }

    // Seal only complete blocks. Never discard raw entries until the encoded block is available.
    void seal() {
        long end = this.data.getLongOr("serial", 0);
        long start = this.data.getLongOr("sealed", 0) + 1;
        while (end - start + 1 >= BLOCK) {
            CompoundTag block = new CompoundTag();
            for (long i = start; i < start + BLOCK; i++) {
                String key = "event_" + i;
                block.put(key, this.data.getCompound(key).orElseThrow(() -> new IllegalStateException("Missing " + key)));
            }
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try {
                NbtIo.writeCompressed(block, bytes);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            this.data.putByteArray("journal_" + start, bytes.toByteArray());
            for (String key : block.keySet()) this.data.remove(key);
            start += BLOCK;
            this.data.putLong("sealed", start - 1);
        }
    }
}
