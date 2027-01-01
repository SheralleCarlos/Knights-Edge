var ASMAPI = Java.type('net.minecraftforge.coremod.api.ASMAPI');
var Opcodes = Java.type('org.objectweb.asm.Opcodes');
var InsnList = Java.type('org.objectweb.asm.tree.InsnList');
var InsnNode = Java.type('org.objectweb.asm.tree.InsnNode');
var VarInsnNode = Java.type('org.objectweb.asm.tree.VarInsnNode');
var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');
var JumpInsnNode = Java.type('org.objectweb.asm.tree.JumpInsnNode');
var LabelNode = Java.type('org.objectweb.asm.tree.LabelNode');
var FrameNode = Java.type('org.objectweb.asm.tree.FrameNode');

var inventory = 'net/minecraft/world/inventory/';
var slot = 'L' + inventory + 'Slot;';
var menu = 'L' + inventory + 'AbstractContainerMenu;';
var stack = 'Lnet/minecraft/world/item/ItemStack;';
var click = 'L' + inventory + 'ClickType;';
var player = 'Lnet/minecraft/world/entity/player/Player;';
var packet = 'Lnet/minecraft/network/protocol/game/ServerboundSetCreativeModeSlotPacket;';
var owner = 'com/sheralle/knightsedge/event/SpearOffhandDisabledEvents';

function install(type, official, srg, desc, predicate, predicateDesc, locals, returnsBoolean) {
    return {
        target: {type: 'CLASS', name: type},
        transformer: function (node) {
            var mapped = ASMAPI.mapMethod(srg);
            var method = null;
            for (var i = 0; i < node.methods.size(); i++) {
                var entry = node.methods.get(i);
                if ((entry.name.equals(mapped) || entry.name.equals(official)) && entry.desc.equals(desc)) {
                    if (method !== null) throw new Error('Duplicate offhand hook target: ' + official);
                    method = entry;
                }
            }
            if (method === null) throw new Error('Missing offhand hook target: ' + official);
            var prefix = new InsnList();
            var proceed = new LabelNode();
            for (var index = 0; index < locals.length; index++) {
                prefix.add(new VarInsnNode(locals[index][0], locals[index][1]));
            }
            prefix.add(new MethodInsnNode(Opcodes.INVOKESTATIC, owner, predicate, predicateDesc, false));
            prefix.add(new JumpInsnNode(Opcodes.IFEQ, proceed));
            if (returnsBoolean) prefix.add(new InsnNode(Opcodes.ICONST_0));
            prefix.add(new InsnNode(returnsBoolean ? Opcodes.IRETURN : Opcodes.RETURN));
            prefix.add(proceed);
            prefix.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
            method.instructions.insert(prefix);
            method.maxStack = Math.max(method.maxStack, locals.length);
            return node;
        }
    };
}

function initializeCoreMod() {
    var ref = Opcodes.ALOAD, integer = Opcodes.ILOAD;
    return {
        spear_offhand_place: install('net.minecraft.world.inventory.Slot', 'mayPlace', 'm_5857_',
            '(' + stack + ')Z', 'rejectPlacement', '(' + slot + stack + ')Z', [[ref, 0], [ref, 1]], true),
        spear_offhand_menu_swap: install('net.minecraft.world.inventory.AbstractContainerMenu', 'doClick', 'm_150430_',
            '(II' + click + player + ')V', 'rejectMenuSwap', '(' + menu + 'II' + click + ')Z',
            [[ref, 0], [integer, 1], [integer, 2], [ref, 3]], false),
        spear_offhand_creative: install('net.minecraft.server.network.ServerGamePacketListenerImpl',
            'handleSetCreativeModeSlot', 'm_5964_', '(' + packet + ')V', 'rejectCreativePlacement',
            '(' + packet + ')Z', [[ref, 1]], false)
    };
}
