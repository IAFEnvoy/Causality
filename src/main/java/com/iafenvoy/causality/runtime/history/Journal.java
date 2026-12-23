package com.iafenvoy.causality.runtime.history;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.nbt.*;

import java.io.*;
import java.nio.ByteBuffer;
import java.util.*;

/** One-based, append-only history. Block position determines the ID; no separate serial counter. */
public final class Journal {
    private static final int BLOCK = 128;
    private static final int CACHE_SIZE = 4;
    private static final Codec<List<JournalRecord>> ENTRIES = JournalRecord.CODEC.listOf(BLOCK, BLOCK);
    public static final Codec<Journal> CODEC = RecordCodecBuilder.<Journal>create(i -> i.group(
            Block.CODEC.listOf().fieldOf("blocks").forGetter(j -> j.blocks),
            JournalRecord.CODEC.listOf(0, BLOCK - 1).fieldOf("tail").forGetter(j -> j.tail),
            Codec.LONG.listOf().fieldOf("publications").forGetter(j -> j.publications)
    ).apply(i, Journal::new)).validate(Journal::validateIndex);

    private DataResult<Journal> validateIndex() {
        long previous = 0;
        for (long id : this.publications) {
            if (id <= previous || id > this.size()) return DataResult.error(() -> "Invalid publication ID " + id);
            previous = id;
        }
        return DataResult.success(this);
    }

    private final List<Block> blocks;
    private final List<JournalRecord> tail;
    private final List<Long> publications;
    private final LinkedHashMap<Integer, List<JournalRecord>> cache = new LinkedHashMap<>(8, 0.75f, true);

    public Journal() {
        this(List.of(), List.of(), List.of());
    }

    private Journal(List<Block> blocks, List<JournalRecord> tail, List<Long> publications) {
        this.blocks = new ArrayList<>(blocks);
        this.tail = new ArrayList<>(tail);
        this.publications = new ArrayList<>(publications);
    }

    public long size() {
        return (long) this.blocks.size() * BLOCK + this.tail.size();
    }

    public List<Long> publications() {
        return Collections.unmodifiableList(this.publications);
    }

    public void append(long id, JournalRecord record) {
        if (id != this.size() + 1) throw new IllegalStateException("Unexpected event ID " + id);
        if (this.tail.size() == BLOCK - 1) {
            List<JournalRecord> complete = new ArrayList<>(this.tail);
            complete.add(record);
            this.blocks.add(Block.compress(complete));
            this.tail.clear();
        } else this.tail.add(record);
        if (record instanceof JournalRecord.Chapter || record instanceof JournalEntry e && e.views().isPresent())
            this.publications.add(id);
    }

    public JournalRecord read(long id) {
        if (id < 1 || id > this.size()) throw new IllegalArgumentException("Missing event " + id);
        int block = Math.toIntExact((id - 1) / BLOCK);
        int offset = (int) ((id - 1) % BLOCK);
        if (block == this.blocks.size()) return this.tail.get(offset);
        List<JournalRecord> entries = this.cache.computeIfAbsent(block, i -> this.blocks.get(i).decode());
        if (this.cache.size() > CACHE_SIZE) this.cache.pollFirstEntry();
        return entries.get(offset);
    }

    private record Block(byte[] bytes) {
        private static final Codec<Block> CODEC = Codec.BYTE_BUFFER.xmap(buffer -> {
            byte[] bytes = new byte[buffer.remaining()];
            buffer.duplicate().get(bytes);
            return new Block(bytes);
        }, block -> ByteBuffer.wrap(block.bytes));

        static Block compress(List<JournalRecord> records) {
            CompoundTag tag = new CompoundTag();
            tag.put("entries", ENTRIES.encodeStart(NbtOps.INSTANCE, records).getOrThrow());
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try {
                NbtIo.writeCompressed(tag, out);
                return new Block(out.toByteArray());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        List<JournalRecord> decode() {
            try {
                CompoundTag tag = NbtIo.readCompressed(new ByteArrayInputStream(this.bytes), NbtAccounter.create(64L << 20));
                return ENTRIES.parse(NbtOps.INSTANCE, tag.get("entries")).getOrThrow();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }
}
