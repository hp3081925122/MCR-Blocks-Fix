package org.hp.mcr_blocks_fix.transform;

import cpw.mods.modlauncher.api.ITransformer;
import cpw.mods.modlauncher.api.ITransformerVotingContext;
import cpw.mods.modlauncher.api.TargetType;
import cpw.mods.modlauncher.api.TransformerVoteResult;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashSet;
import java.util.Set;

// 将目标 MCreator 方块的 canHarvestBlock 方法统一改为始终允许采集
public final class MCreatorBlockTransformer implements ITransformer<ClassNode> {
    private static final Logger LOGGER = LoggerFactory.getLogger("McrBlocksFixTransformer");
    private static final String METHOD_NAME = "canHarvestBlock";
    private static final String METHOD_DESC = "(Lnet/minecraft/world/level/block/state/BlockState;"
            + "Lnet/minecraft/world/level/BlockGetter;"
            + "Lnet/minecraft/core/BlockPos;"
            + "Lnet/minecraft/world/entity/player/Player;)Z";
    private final Set<Target<ClassNode>> targets = new LinkedHashSet<>();

    public MCreatorBlockTransformer(final Set<String> targetClasses) {
        for (String targetClass : targetClasses) {
            targets.add(Target.targetClass(targetClass));
        }
    }

    @Override
    public ClassNode transform(final ClassNode input, final ITransformerVotingContext context) {
        MethodNode method = findMethod(input);
        if (method == null) {
            method = new MethodNode(Opcodes.ACC_PUBLIC, METHOD_NAME, METHOD_DESC, null, null);
            input.methods.add(method);
        }

        replaceWithAlwaysTrue(method);
        LOGGER.debug("Transformed MCreator block class: {}", input.name);
        return input;
    }

    @Override
    public TransformerVoteResult castVote(final ITransformerVotingContext context) {
        return TransformerVoteResult.YES;
    }

    @Override
    public Set<Target<ClassNode>> targets() {
        return targets;
    }

    @Override
    public TargetType<ClassNode> getTargetType() {
        return TargetType.CLASS;
    }

    // 精确查找 NeoForge IBlockExtension#canHarvestBlock 方法，避免误改其他重载方法
    private static MethodNode findMethod(final ClassNode input) {
        for (MethodNode method : input.methods) {
            if (METHOD_NAME.equals(method.name) && METHOD_DESC.equals(method.desc)) {
                return method;
            }
        }
        return null;
    }

    // 清理原方法体并写入固定的 true 返回值，不改变方块硬度和挖掘进度
    private static void replaceWithAlwaysTrue(final MethodNode method) {
        method.instructions.clear();
        method.tryCatchBlocks.clear();
        if (method.localVariables != null) {
            method.localVariables.clear();
        }

        InsnList instructions = method.instructions;
        instructions.add(new InsnNode(Opcodes.ICONST_1));
        instructions.add(new InsnNode(Opcodes.IRETURN));
        method.maxStack = 1;
        method.maxLocals = 5;
    }
}
