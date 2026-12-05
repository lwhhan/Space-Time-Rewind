package com.jiudu.spacetime.record;

import net.minecraft.block.entity.BlockEntity;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;

/**
 * 容器内容快照：把箱子、熔炉、漏斗、投掷器等 Inventory 里的物品
 * 序列化成 NBT，回退时再写回去。
 */
public final class InventorySnapshot {

    private InventorySnapshot() {
    }

    /**
     * 抓取容器内容。
     *
     * @return 物品 NBT 列表；不是容器或容器为空时返回 null
     */
    public static NbtList capture(BlockEntity blockEntity) {
        if (!(blockEntity instanceof Inventory inventory)) {
            return null;
        }

        NbtList list = new NbtList();
        boolean hasItem = false;

        for (int slot = 0; slot < inventory.size(); slot++) {
            ItemStack stack = inventory.getStack(slot);
            if (stack.isEmpty()) {
                continue;
            }

            NbtCompound entry = new NbtCompound();
            entry.putByte("Slot", (byte) slot);
            stack.writeNbt(entry);
            list.add(entry);
            hasItem = true;
        }

        return hasItem ? list : null;
    }

    /** 把快照写回容器，先清空原有内容避免重复。 */
    public static void restore(BlockEntity blockEntity, NbtList list) {
        if (list == null || !(blockEntity instanceof Inventory inventory)) {
            return;
        }

        for (int slot = 0; slot < inventory.size(); slot++) {
            inventory.setStack(slot, ItemStack.EMPTY);
        }

        for (NbtElement element : list) {
            if (!(element instanceof NbtCompound entry)) {
                continue;
            }

            int slot = entry.getByte("Slot") & 255;
            if (slot >= inventory.size()) {
                continue;
            }

            ItemStack stack = ItemStack.fromNbt(entry);
            inventory.setStack(slot, stack);
        }
    }
}
