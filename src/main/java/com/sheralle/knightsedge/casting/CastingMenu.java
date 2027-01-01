package com.sheralle.knightsedge.casting;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;

public final class CastingMenu extends AbstractContainerMenu {
    public final CastingMachineEntity machine;
    public final int machineSlots;
    public final int inventoryStart;
    private final net.minecraft.world.SimpleContainer preview = new net.minecraft.world.SimpleContainer(1);
    public CastingMenu(int id, Inventory inv, CastingRegistry.Kind kind, BlockPos pos) {
        this(id, inv, clientMachine(inv, kind, pos));
    }
    private static CastingMachineEntity clientMachine(Inventory inv, CastingRegistry.Kind kind, BlockPos pos) {
        CastingMachineEntity dummy = new CastingMachineEntity(kind, pos, CastingRegistry.block(kind).get().defaultBlockState()); dummy.setLevel(inv.player.level()); return dummy;
    }
    public CastingMenu(int id, Inventory inv, CastingMachineEntity machine) {
        super(CastingRegistry.MENU.get(machine.kind).get(), id); this.machine = machine;
        machineSlots = machine.kind == CastingRegistry.Kind.FURNACE ? 4 : machine.kind == CastingRegistry.Kind.BENCH ? 3 : 2;
        for (int i = 0; i < machineSlots; i++) {
            final int index = i;
            addSlot(new Slot(machine, i, 16 + i * 36, 68) {
                public boolean mayPlace(ItemStack stack) { return machine.canPlaceItem(index, stack); }
                public boolean mayPickup(Player player) { return machine.canTake(index); }
            });
        }
        addSlot(new Slot(preview, 0, 150, 68) {
            public boolean mayPlace(ItemStack stack) { return false; }
            public boolean mayPickup(Player player) { return false; }
        });
        inventoryStart = machineSlots + 1;
        for (int row = 0; row < 3; row++) for (int col = 0; col < 9; col++) addSlot(new Slot(inv, col + row * 9 + 9, 8 + col * 18, 112 + row * 18));
        for (int col = 0; col < 9; col++) addSlot(new Slot(inv, col, 8 + col * 18, 170));
        addDataSlots(machine.data);
    }
    public boolean stillValid(Player player) { return machine.stillValid(player); }
    public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) { return slot.container != preview; }
    public void broadcastChanges() { if (machine.getLevel() != null && !machine.getLevel().isClientSide) preview.setItem(0, machine.preview()); super.broadcastChanges(); }
    public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= slots.size()) return ItemStack.EMPTY;
        if (index == machineSlots) return ItemStack.EMPTY;
        Slot slot = slots.get(index); if (!slot.hasItem() || !slot.mayPickup(player)) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem(), copy = stack.copy();
        if (index < machineSlots) { if (!moveItemStackTo(stack, inventoryStart, slots.size(), true)) return ItemStack.EMPTY; }
        else { boolean moved = false; for (int i = 0; i < machineSlots; i++) if (slots.get(i).mayPlace(stack)) { moved = moveItemStackTo(stack, i, i + 1, false); if (moved) break; } if (!moved) return ItemStack.EMPTY; }
        if (stack.isEmpty()) slot.set(ItemStack.EMPTY); else slot.setChanged(); slot.onTake(player, stack); machine.changed(true); return copy;
    }
}
