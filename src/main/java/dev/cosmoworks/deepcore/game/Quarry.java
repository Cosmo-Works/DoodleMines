package dev.cosmoworks.deepcore.game;

import dev.cosmoworks.deepcore.model.Ore;
import net.minestom.server.coordinate.BlockVec;
import net.minestom.server.instance.block.Block;
import net.minestom.server.instance.generator.GenerationUnit;

import java.util.Set;
import java.util.SplittableRandom;
import java.util.concurrent.ConcurrentHashMap;

final class Quarry {

    private final Set<BlockVec> depleted = ConcurrentHashMap.newKeySet();

    record Dig(BlockVec cell, long start, int ticks) {
        boolean ready(BlockVec target, long now) {
            return cell.equals(target) && now - start >= Math.max(1, ticks - 2);
        }
    }

    static Ore oreAt(BlockVec cell) {
        int x = cell.blockX();
        int z = cell.blockZ();
        int radius = Math.max(Math.abs(x), Math.abs(z));

        if (cell.blockY() != 64 || radius < 3 || radius > 11) {
            return null;
        }

        int roll = new SplittableRandom(((long) x << 32) ^ (z & 0xffffffffL)).nextInt(100);
        if (roll < 2) return Ore.EMERALD;
        if (roll < 8) return Ore.DIAMOND;
        if (roll < 23) return Ore.GOLD;
        if (roll < 50) return Ore.IRON;
        return Ore.COAL;
    }

    static Block block(Ore ore) {
        return switch (ore) {
            case COAL -> Block.COAL_ORE;
            case IRON -> Block.IRON_ORE;
            case GOLD -> Block.GOLD_ORE;
            case DIAMOND -> Block.DIAMOND_ORE;
            case EMERALD -> Block.EMERALD_ORE;
        };
    }

    void generate(GenerationUnit unit) {
        var blocks = unit.modifier();
        var from = unit.absoluteStart();
        var to = unit.absoluteEnd();

        for (int x = Math.max(-15, from.blockX()); x < Math.min(16, to.blockX()); x++) {
            for (int z = Math.max(-15, from.blockZ()); z < Math.min(16, to.blockZ()); z++) {
                var cell = new BlockVec(x, 64, z);
                var ore = oreAt(cell);
                int radius = Math.max(Math.abs(x), Math.abs(z));
                boolean lamp = (x + z) % 4 == 0;
                blocks.setBlock(x, 63, z, Block.BEDROCK);
                if (ore != null) {
                    blocks.setBlock(cell, depleted.contains(cell) ? Block.SMOOTH_BASALT : block(ore));
                } else if (radius == 2 || radius == 12) {
                    blocks.setBlock(cell, lamp ? Block.SEA_LANTERN : Block.CUT_COPPER);
                } else {
                    blocks.setBlock(cell, Block.DEEPSLATE_TILES);
                }
                if (radius == 15) {
                    blocks.setBlock(x, 65, z, Block.POLISHED_BLACKSTONE_BRICKS);
                    blocks.setBlock(x, 66, z, lamp ? Block.SEA_LANTERN : Block.CUT_COPPER);
                    blocks.setBlock(x, 67, z, Block.POLISHED_BLACKSTONE_BRICKS);
                }
            }
        }
    }

    boolean claim(BlockVec cell) {
        return depleted.add(cell);
    }

    void release(BlockVec cell) {
        depleted.remove(cell);
    }

}
