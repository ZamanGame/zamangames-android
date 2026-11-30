package com.sanasoftware.zamangames;

import static org.junit.Assert.*;
import org.junit.Test;
import java.util.Arrays;

public class CoversTest {
    @Test public void matchesRegionAndRoman() {
        assertEquals("Tekken 3 (USA)", Covers.pickBest(Arrays.asList("Tekken 3 (Japan)", "Tekken 3 (USA)", "Tekken 2 (USA)"), "Tekken 3"));
        assertEquals("Legend of Zelda, The - A Link to the Past (USA)", Covers.pickBest(Arrays.asList("Legend of Zelda, The - A Link to the Past (USA)", "Legend of Zelda, The (USA)"), "The Legend of Zelda - A Link to the Past (USA).sfc".replace(".sfc", "")));
        assertEquals("God of War II (USA)", Covers.pickBest(Arrays.asList("God of War (USA)", "God of War II (USA)"), "God of War 2"));
        assertNull(Covers.pickBest(Arrays.asList("Tekken 2 (USA)"), "Tekken 3"));
        assertEquals("Sonic the Hedgehog (USA, Europe)", Covers.pickBest(Arrays.asList("Sonic the Hedgehog (USA, Europe) (Rev 1)", "Sonic the Hedgehog (USA, Europe)"), "Sonic the Hedgehog"));
    }
    @Test public void rawNamesAndTitles() {
        assertEquals("Crash Bash (USA)", Covers.pickBest(Arrays.asList("Crash Bandicoot (USA)", "Crash Bash (USA)", "Crash Bash (Europe)"), "crashbash"));
        assertEquals("The Legend of Zelda - A Link to the Past", Covers.title("Legend of Zelda, The - A Link to the Past (USA)"));
        assertEquals("Crash Bash", Covers.title("Crash Bash (USA) (Rev 1)"));
    }
}
