package local.storyreader;

import org.junit.Test;
import static org.junit.Assert.*;

public class VisionTest {
    private static final int WHITE = 0xffffff;
    private final Vision.Point center = new Vision.Point(1, 1);
    private final Vision.Mark mark = new Vision.Mark(0, 0, 2, 2, 2, 2,
            new int[] {0, WHITE, WHITE, 0});

    private boolean matches(int... pixels) {
        return mark.hasVisibleContrast(new Vision.Frame(2, 2, pixels), center);
    }

    @Test public void rejectsWhiteFlash() {
        assertFalse(matches(WHITE, WHITE, WHITE, WHITE));
    }

    @Test public void rejectsInvertedPattern() {
        assertFalse(matches(WHITE, 0, 0, WHITE));
    }

    @Test public void acceptsVisiblePattern() {
        assertTrue(matches(0, WHITE, WHITE, 0));
    }
}
