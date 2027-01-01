var ASMAPI=Java.type('net.minecraftforge.coremod.api.ASMAPI');
var O=Java.type('org.objectweb.asm.Opcodes');
var IL=Java.type('org.objectweb.asm.tree.InsnList');
var I=Java.type('org.objectweb.asm.tree.InsnNode');
var V=Java.type('org.objectweb.asm.tree.VarInsnNode');
var M=Java.type('org.objectweb.asm.tree.MethodInsnNode');
var J=Java.type('org.objectweb.asm.tree.JumpInsnNode');
var L=Java.type('org.objectweb.asm.tree.LabelNode');
var F=Java.type('org.objectweb.asm.tree.FrameNode');
var ArrayList=Java.type('java.util.ArrayList');
var helper='com/sheralle/knightsedge/casting/CastingWorldContextV009';
var getter='Lnet/minecraft/world/level/BlockGetter;';
var pos='Lnet/minecraft/core/BlockPos;';
var shape='Lnet/minecraft/world/phys/shapes/VoxelShape;';
var direction='Lnet/minecraft/core/Direction;';
var state='Lnet/minecraft/world/level/block/state/BlockState;';
var chunk='Lnet/minecraft/world/level/chunk/LevelChunk;';
function fail(s){throw new Error('CASTING_WORLD_CONTEXT_V1 '+s);}
function method(node,srg,official,desc) {
    var mapped=ASMAPI.mapMethod(srg),found=null;
    for(var i=0;i<node.methods.size();i++) {
        var m=node.methods.get(i);
        if((m.name.equals(mapped)||m.name.equals(official))&&m.desc.equals(desc)) {
            if(found!==null)fail('ambiguous '+official+desc);
            found=m;
        }
    }
    if(found===null || (found.access&O.ACC_ABSTRACT)!==0)fail('missing '+official+desc);
    for(var j=0;j<found.instructions.size();j++) {
        var insn=found.instructions.get(j);
        if(insn.getOpcode()===O.INVOKESTATIC && insn.owner.equals(helper))fail('duplicate '+official);
    }
    return found;
}
function returns(method,opcode,make) {
    var count=0;
    for(var insn=method.instructions.getFirst();insn!==null;) {
        var next=insn.getNext();
        if(insn.getOpcode()===opcode){method.instructions.insertBefore(insn,make());count++;}
        insn=next;
    }
    if(count===0)fail('no native return '+method.name);
    method.maxStack+=5;
    ASMAPI.log('INFO','CASTING_WORLD_CONTEXT_V1 '+method.name+' native exits='+count);
}
function marker(node) {
    var name='knightsedge$castingWorldContext$v1';
    for(var i=0;i<node.methods.size();i++)if(node.methods.get(i).name.equals(name))fail('duplicate world marker');
    var MethodNode=Java.type('org.objectweb.asm.tree.MethodNode');
    var m=new MethodNode(O.ACC_PUBLIC|O.ACC_STATIC|O.ACC_SYNTHETIC,name,'()I',null,null);
    m.instructions.add(new I(O.ICONST_1));m.instructions.add(new I(O.IRETURN));m.maxStack=1;m.maxLocals=0;node.methods.add(m);
    return node;
}
function stateProjection(node) {
    var two='('+getter+pos+')',three='('+getter+pos+'Lnet/minecraft/world/phys/shapes/CollisionContext;)';
    var hooks=[
        ['m_60808_','getShape',two+shape,'physical',shape,O.ARETURN],
        ['m_60651_','getShape',three+shape,'physical',shape,O.ARETURN],
        ['m_60812_','getCollisionShape',two+shape,'physical',shape,O.ARETURN],
        ['m_60742_','getCollisionShape',three+shape,'physical',shape,O.ARETURN],
        ['m_60768_','getOcclusionShape',two+shape,'occlusion',shape,O.ARETURN],
        ['m_60816_','getBlockSupportShape',two+shape,'physical',shape,O.ARETURN],
        ['m_60838_','isCollisionShapeFullBlock',two+'Z','collisionFull','Z',O.IRETURN],
        ['m_60804_','isSolidRender',two+'Z','solidRender','Z',O.IRETURN],
        ['m_60792_','getShadeBrightness',two+'F','shadeBrightness','F',O.FRETURN],
        ['m_60739_','getLightBlock',two+'I','lightBlock','I',O.IRETURN]
    ];
    for(var i=0;i<hooks.length;i++) {
        var h=hooks[i],nativeMethod=method(node,h[0],h[1],h[2]);
        (function(entry,target){returns(target,entry[5],function(){
            var patch=new IL();patch.add(new V(O.ALOAD,1));patch.add(new V(O.ALOAD,2));
            patch.add(new M(O.INVOKESTATIC,helper,entry[3],'('+entry[4]+getter+pos+')'+entry[4],false));
            return patch;
        });})(h,nativeMethod);
    }
    var face=method(node,'m_60655_','getFaceOcclusionShape','('+getter+pos+direction+')'+shape);
    returns(face,O.ARETURN,function(){
        var patch=new IL();patch.add(new V(O.ALOAD,1));patch.add(new V(O.ALOAD,2));patch.add(new V(O.ALOAD,3));
        patch.add(new M(O.INVOKESTATIC,helper,'faceOcclusion','('+shape+getter+pos+direction+')'+shape,false));return patch;
    });
    var support='Lnet/minecraft/world/level/block/SupportType;';
    var field=Java.type('org.objectweb.asm.tree.FieldInsnNode');
    var shortSturdy=method(node,'m_60783_','isFaceSturdy','('+getter+pos+direction+')Z');
    var longSturdy=method(node,'m_60659_','isFaceSturdy','('+getter+pos+direction+support+')Z');
    function sturdyPatch(full) {
        var patch=new IL();patch.add(new V(O.ALOAD,0));patch.add(new V(O.ALOAD,1));patch.add(new V(O.ALOAD,2));patch.add(new V(O.ALOAD,3));
        if(full)patch.add(new V(O.ALOAD,4));else patch.add(new field(O.GETSTATIC,'net/minecraft/world/level/block/SupportType','FULL',support));
        patch.add(new M(O.INVOKESTATIC,helper,'sturdy','(ZLnet/minecraft/world/level/block/state/BlockBehaviour$BlockStateBase;'+getter+pos+direction+support+')Z',false));return patch;
    }
    returns(shortSturdy,O.IRETURN,function(){return sturdyPatch(false);});
    returns(longSturdy,O.IRETURN,function(){return sturdyPatch(true);});
    return marker(node);
}
function storage(node) {
    var target=method(node,'m_6978_','setBlockState','('+pos+state+'Z)'+state);
    var entry=new IL();entry.add(new V(O.ALOAD,0));entry.add(new V(O.ALOAD,1));entry.add(new V(O.ALOAD,2));
    entry.add(new M(O.INVOKESTATIC,helper,'beforeStorage','('+chunk+pos+state+')V',false));target.instructions.insert(entry);
    returns(target,O.ARETURN,function(){
        var patch=new IL();patch.add(new V(O.ALOAD,0));patch.add(new V(O.ALOAD,1));patch.add(new V(O.ALOAD,2));
        patch.add(new M(O.INVOKESTATIC,helper,'afterStorage','('+state+chunk+pos+state+')'+state,false));return patch;
    });
    var entity='Lnet/minecraft/world/level/block/entity/BlockEntity;';
    var put=method(node,'m_142169_','setBlockEntity','('+entity+')V');
    var before=new IL();before.add(new V(O.ALOAD,0));before.add(new V(O.ALOAD,1));
    before.add(new M(O.INVOKESTATIC,helper,'beforeEntity','('+chunk+entity+')V',false));put.instructions.insert(before);
    returns(put,O.RETURN,function(){
        var patch=new IL();patch.add(new V(O.ALOAD,0));patch.add(new V(O.ALOAD,1));
        patch.add(new M(O.INVOKESTATIC,helper,'afterEntity','('+chunk+entity+')V',false));return patch;
    });
    var remove=method(node,'m_8114_','removeBlockEntity','('+pos+')V'),beforeRemove=new IL();
    beforeRemove.add(new V(O.ALOAD,0));beforeRemove.add(new V(O.ALOAD,1));
    beforeRemove.add(new M(O.INVOKESTATIC,helper,'beforeEntityRemoval','('+chunk+pos+')V',false));remove.instructions.insert(beforeRemove);remove.maxStack=Math.max(remove.maxStack,2);
    var packet=method(node,'m_187971_','replaceWithPacketData','(Lnet/minecraft/network/FriendlyByteBuf;Lnet/minecraft/nbt/CompoundTag;Ljava/util/function/Consumer;)V');
    var patch=new IL();patch.add(new V(O.ALOAD,0));patch.add(new M(O.INVOKESTATIC,helper,'chunkInvalidating','('+chunk+')V',false));
    packet.instructions.insert(patch);packet.maxStack=Math.max(packet.maxStack,1);
    return marker(node);
}
function faceCache(node) {
    var target=method(node,'m_152444_','shouldRenderFace','('+state+getter+pos+direction+pos+')Z');
    var patch=new IL(),vanilla=new L(),stack=new ArrayList();stack.add(O.INTEGER);
    for(var i=0;i<5;i++)patch.add(new V(O.ALOAD,i));
    patch.add(new M(O.INVOKESTATIC,helper,'faceDecision','('+state+getter+pos+direction+pos+')I',false));
    patch.add(new I(O.DUP));patch.add(new I(O.ICONST_M1));patch.add(new J(O.IF_ICMPEQ,vanilla));patch.add(new I(O.IRETURN));
    patch.add(vanilla);patch.add(new F(O.F_SAME1,0,null,1,stack.toArray()));patch.add(new I(O.POP));
    target.instructions.insert(patch);target.maxStack=Math.max(target.maxStack,5);return marker(node);
}
function initializeCoreMod() {
    return {
        'casting_world_state_v1':{'target':{'type':'CLASS','name':'net.minecraft.world.level.block.state.BlockBehaviour$BlockStateBase'},'transformer':stateProjection},
        'casting_world_storage_v1':{'target':{'type':'CLASS','name':'net.minecraft.world.level.chunk.LevelChunk'},'transformer':storage},
        'casting_world_face_cache_v1':{'target':{'type':'CLASS','name':'net.minecraft.world.level.block.Block'},'transformer':faceCache}
    };
}
