package dev.cosmoworks.deepcore.game;

import dev.cosmoworks.deepcore.model.Ore;
import net.minestom.server.coordinate.BlockVec;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuarryTest {

    @Test
    void generatorProtectsSpawnAndRimAndProvidesAllFiveOres() {

        var ores = EnumSet.noneOf(Ore.class);

        for (int x = -11; x <= 11; x++) {
            for (int z = -11; z <= 11; z++) {
                var cell = new BlockVec(x, 64, z);
                var ore = Quarry.oreAt(cell);
                if (Math.abs(x) <= 2 && Math.abs(z) <= 2) {
                    assertNull(ore);
                } else {
                    ores.add(ore);
                    assertEquals(ore, Quarry.oreAt(cell));
                }
            }
        }

        assertEquals(EnumSet.allOf(Ore.class), ores);
        assertNull(Quarry.oreAt(new BlockVec(-12, 64, 0)));
        assertNull(Quarry.oreAt(new BlockVec(5, 65, 0)));
    }

    @Test
    void breakNeedsTheSameCellAndEnoughTime() {
        var cell = new BlockVec(5, 64, 0);
        var dig = new Quarry.Dig(cell, 100, 15);

        assertFalse(dig.ready(cell, 101));
        assertFalse(dig.ready(cell.add(1, 0, 0), 115));
        assertTrue(dig.ready(cell, 115));
    }

    @Test
    void depletedOreCannotPayTwiceUntilRestored() {
        var cell = new BlockVec(5, 64, 0);
        var quarry = new Quarry();

        assertTrue(quarry.claim(cell));
        assertFalse(quarry.claim(cell));

        quarry.release(cell);

        assertTrue(quarry.claim(cell));
    }
}
