var ASMAPI = Java.type('net.minecraftforge.coremod.api.ASMAPI');
var Opcodes = Java.type('org.objectweb.asm.Opcodes');
var InsnList = Java.type('org.objectweb.asm.tree.InsnList');
var InsnNode = Java.type('org.objectweb.asm.tree.InsnNode');
var VarInsnNode = Java.type('org.objectweb.asm.tree.VarInsnNode');
var FieldInsnNode = Java.type('org.objectweb.asm.tree.FieldInsnNode');
var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');
var MethodNode = Java.type('org.objectweb.asm.tree.MethodNode');
var JumpInsnNode = Java.type('org.objectweb.asm.tree.JumpInsnNode');
var LabelNode = Java.type('org.objectweb.asm.tree.LabelNode');
var FrameNode = Java.type('org.objectweb.asm.tree.FrameNode');
var ArrayList = Java.type('java.util.ArrayList');

var contextClass = 'net/minecraft/world/level/ClipContext';
var blockGetterClass = 'net/minecraft/world/level/BlockGetter';
var hitClass = 'net/minecraft/world/phys/BlockHitResult';
var helperClass = 'com/sheralle/knightsedge/casting/CastingSelection';
var modeMethod = 'knightsedge$castingOutlineNone$v1';
var clipDesc = '(L' + contextClass + ';)L' + hitClass + ';';
var helperDesc = '(L' + hitClass + ';L' + blockGetterClass + ';L' + contextClass + ';)L' + hitClass + ';';

function fail(message) {
    throw new Error('CASTING_SELECTION_HOOK_V1: ' + message);
}

function field(node, srgName, officialName, descriptor) {
    var mapped = ASMAPI.mapField(srgName);
    var found = null;
    for (var i = 0; i < node.fields.size(); i++) {
        var entry = node.fields.get(i);
        if ((entry.name.equals(mapped) || entry.name.equals(officialName)) && entry.desc.equals(descriptor)) {
            if (found !== null) fail('ambiguous field ' + officialName);
            found = entry;
        }
    }
    if (found === null) fail('missing field ' + officialName);
    return found.name;
}

function installMode(node) {
    for (var i = 0; i < node.methods.size(); i++)
        if (node.methods.get(i).name.equals(modeMethod)) fail('duplicate mode predicate');
    var blockDesc = 'L' + contextClass + '$Block;';
    var fluidDesc = 'L' + contextClass + '$Fluid;';
    var blockField = field(node, 'f_45684_', 'block', blockDesc);
    var fluidField = field(node, 'f_45685_', 'fluid', fluidDesc);
    var method = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_SYNTHETIC,
        modeMethod, '()Z', null, null);
    method.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
    method.instructions.add(new FieldInsnNode(Opcodes.GETFIELD, contextClass, blockField, blockDesc));
    method.instructions.add(new FieldInsnNode(Opcodes.GETSTATIC, contextClass + '$Block', 'OUTLINE', blockDesc));
    method.instructions.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, 'java/lang/Enum', 'equals', '(Ljava/lang/Object;)Z', false));
    method.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
    method.instructions.add(new FieldInsnNode(Opcodes.GETFIELD, contextClass, fluidField, fluidDesc));
    method.instructions.add(new FieldInsnNode(Opcodes.GETSTATIC, contextClass + '$Fluid', 'NONE', fluidDesc));
    method.instructions.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, 'java/lang/Enum', 'equals', '(Ljava/lang/Object;)Z', false));
    method.instructions.add(new InsnNode(Opcodes.IAND));
    method.instructions.add(new InsnNode(Opcodes.IRETURN));
    method.maxStack = 4;
    method.maxLocals = 1;
    node.methods.add(method);
    ASMAPI.log('INFO', 'CASTING_SELECTION_HOOK_V1 mode=OUTLINE/NONE installed');
    return node;
}

function installClip(node) {
    for (var f = 0; f < node.methods.size(); f++)
        if (node.methods.get(f).name.equals('knightsedge$castingPickupHook$v1')) fail('duplicate clip marker');
    var mapped = ASMAPI.mapMethod('m_45547_');
    var method = null;
    for (var i = 0; i < node.methods.size(); i++) {
        var entry = node.methods.get(i);
        if ((entry.name.equals(mapped) || entry.name.equals('clip')) && entry.desc.equals(clipDesc)) {
            if (method !== null) fail('ambiguous BlockGetter.clip');
            method = entry;
        }
    }
    if (method === null || (method.access & (Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT)) !== 0)
        fail('missing default BlockGetter.clip');
    var exit = null;
    var count = 0;
    for (var j = 0; j < method.instructions.size(); j++) {
        var insn = method.instructions.get(j);
        if (insn.getOpcode() === Opcodes.INVOKESTATIC && insn.owner.equals(helperClass))
            fail('duplicate pickup hook');
        if (insn.getOpcode() === Opcodes.ARETURN) { exit = insn; count++; }
    }
    if (count !== 1) fail('expected one native clip return, found ' + count);
    var patch = new InsnList();
    var done = new LabelNode();
    patch.add(new VarInsnNode(Opcodes.ALOAD, 1));
    patch.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, contextClass, modeMethod, '()Z', false));
    patch.add(new JumpInsnNode(Opcodes.IFEQ, done));
    patch.add(new VarInsnNode(Opcodes.ALOAD, 0));
    patch.add(new VarInsnNode(Opcodes.ALOAD, 1));
    patch.add(new MethodInsnNode(Opcodes.INVOKESTATIC, helperClass, 'afterClip', helperDesc, false));
    patch.add(done);
    var stack = new ArrayList();
    stack.add(hitClass);
    patch.add(new FrameNode(Opcodes.F_SAME1, 0, null, 1, stack.toArray()));
    method.instructions.insertBefore(exit, patch);
    method.maxStack = Math.max(method.maxStack, 3);
    var marker = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC,
        'knightsedge$castingPickupHook$v1', '()I', null, null);
    marker.instructions.add(new InsnNode(Opcodes.ICONST_1));
    marker.instructions.add(new InsnNode(Opcodes.IRETURN));
    marker.maxStack = 1;
    marker.maxLocals = 0;
    node.methods.add(marker);
    ASMAPI.log('INFO', 'CASTING_SELECTION_HOOK_V1 BlockGetter.clip single-return installed');
    return node;
}

function initializeCoreMod() {
    return {
        'casting_outline_mode_v1': {
            'target': { 'type': 'CLASS', 'name': 'net.minecraft.world.level.ClipContext' },
            'transformer': installMode
        },
        'casting_outline_pick_v1': {
            'target': { 'type': 'CLASS', 'name': 'net.minecraft.world.level.BlockGetter' },
            'transformer': installClip
        }
    };
}
