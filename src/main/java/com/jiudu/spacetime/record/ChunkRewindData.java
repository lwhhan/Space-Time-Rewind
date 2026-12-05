package com.jiudu.spacetime.record;

import com.jiudu.spacetime.config.RewindConfig;
import net.minecraft.util.math.ChunkPos;

import java.util.ArrayList;
import java.util.List;

/**
 * 单个区块的变化记录缓冲区。
 *
 * <p>记录按时间顺序追加，超时或超出上限时从头部丢弃。</p>
 */
public class ChunkRewindData {

    private final ChunkPos chunkPos;
    private final List<BlockChange> changes = new ArrayList<>();

    public ChunkRewindData(ChunkPos chunkPos) {
        this.chunkPos = chunkPos;
    }

    public ChunkPos chunkPos() {
        return chunkPos;
    }

    public void add(BlockChange change) {
        changes.add(change);

        int max = RewindConfig.get().maxRecordsPerChunk;
        if (changes.size() > max) {
            changes.subList(0, changes.size() - max).clear();
        }
    }

    /**
     * 丢弃早于 cutoff 的记录。
     *
     * <p>记录按时间顺序追加，所以只需要从头部扫到第一条未过期的记录为止，
     * 不用每次遍历整条列表——大规模爆炸后列表很长，全量 removeIf 会明显掉帧。</p>
     */
    public void prune(long cutoff) {
        int expired = 0;
        int size = changes.size();
        while (expired < size && changes.get(expired).time() < cutoff) {
            expired++;
        }
        if (expired > 0) {
            changes.subList(0, expired).clear();
        }
    }

    public boolean isEmpty() {
        return changes.isEmpty();
    }

    public int size() {
        return changes.size();
    }

    public void clear() {
        changes.clear();
    }

    /** 返回快照，避免回退时遍历中被修改。 */
    public List<BlockChange> snapshot() {
        return new ArrayList<>(changes);
    }
}
