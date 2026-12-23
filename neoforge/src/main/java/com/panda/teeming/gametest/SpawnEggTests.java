package com.panda.teeming.gametest;

import com.panda.teeming.registry.ModMobs;
import com.panda.teeming.roster.RosterStats;
import com.panda.teeming.spawn.TeemingSpawns;
import com.panda.teeming.TeemingMod;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** The spawn eggs, used as players and dispensers use them. */
final class SpawnEggTests {
    private SpawnEggTests() {}

    static void register(BiConsumer<String, Consumer<GameTestHelper>> out) {
        out.accept("spawn_egg_by_hand", SpawnEggTests::byHand);
        out.accept("spawn_egg_dispensed", SpawnEggTests::dispensed);
    }

    private static List<Entity> teemingMobs(GameTestHelper helper) {
        return helper.getLevel().getEntitiesOfClass(Entity.class, new AABB(helper.absolutePos(new BlockPos(5, 3, 5))).inflate(8),
                e -> BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getNamespace().equals(TeemingMod.MODID));
    }

    /** Every mob's egg, used on the top of a block, brings that mob and spends the egg. */
    private static void byHand(GameTestHelper helper) {
        BlockPos ground = helper.absolutePos(new BlockPos(5, 1, 5));
        helper.getLevel().setBlockAndUpdate(ground, Blocks.STONE.defaultBlockState());
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        List<String> off = new ArrayList<>();
        for (RosterStats.Entry row : RosterStats.ALL) {
            Item egg = BuiltInRegistries.ITEM.getValue(TeemingMod.id(row.id() + "_spawn_egg"));
            ItemStack stack = new ItemStack(egg, 2);
            player.setItemInHand(InteractionHand.MAIN_HAND, stack);
            stack.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(ground).add(0, 0.5, 0), Direction.UP, ground, false)));
            List<Entity> came = teemingMobs(helper);
            if (came.stream().noneMatch(e -> e.getType() == TeemingSpawns.type(row).orElseThrow())) off.add(row.id() + " did not come");
            else if (stack.getCount() != 1) off.add(row.id() + "'s egg was not spent");
            came.forEach(Entity::discard);
        }
        helper.assertTrue(off.isEmpty(), off.size() + " eggs: " + off);
        helper.succeed();
    }

    /** A powered dispenser places the mob in front of it instead of dropping the egg. */
    private static void dispensed(GameTestHelper helper) {
        BlockPos at = new BlockPos(5, 1, 5);
        helper.setBlock(at, Blocks.DISPENSER.defaultBlockState().setValue(DispenserBlock.FACING, Direction.UP));
        helper.getBlockEntity(at, DispenserBlockEntity.class).setItem(0, new ItemStack(ModMobs.THORNHORN_SPAWN_EGG.get()));
        helper.setBlock(at.east(), Blocks.REDSTONE_BLOCK);
        helper.runAtTickTime(10, () -> {
            helper.assertTrue(teemingMobs(helper).stream().anyMatch(e -> e.getType() == ModMobs.THORNHORN.get()), "the dispenser placed a thornhorn");
            helper.assertTrue(helper.getBlockEntity(at, DispenserBlockEntity.class).isEmpty(), "and spent the egg");
            helper.succeed();
        });
    }
}
