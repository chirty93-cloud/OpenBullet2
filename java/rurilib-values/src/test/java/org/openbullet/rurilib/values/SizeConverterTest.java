package org.openbullet.rurilib.values;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SizeConverterTest {
    @Test
    void formatsHalfwayValuesAwayFromZero() {
        assertEquals("1.13 KB", SizeConverter.toReadableSize(1125));
        assertEquals("-1.13 KB", SizeConverter.toReadableSize(-1125));
    }

    @Test
    void roundsToEvenAtFifteenSignificantDigitsBeforeFormatting() {
        // The exact binary values are 1000.000244140625 and 1000.000732421875 Mibit.
        assertEquals("1000.0002441406200 Mibit", SizeConverter.toReadableSize(131_072_032, true, true, 13));
        assertEquals("1000.0007324218800 Mibit", SizeConverter.toReadableSize(131_072_096, true, true, 13));
        assertEquals("-1000.0002441406200 Mibit", SizeConverter.toReadableSize(-131_072_032, true, true, 13));
    }

    @Test
    void choosesPrefixBeforeMultiplyingByEight() {
        assertEquals("7992 bit", SizeConverter.toReadableSize(999, true, false, 0));
        assertEquals("8.00 Kibit", SizeConverter.toReadableSize(1024, true, true, 2));
    }

    @Test
    void supportsLargeSizesWithoutOverflow() {
        assertEquals("9.22 EB", SizeConverter.toReadableSize(Long.MAX_VALUE));
        assertEquals("8.00 EiB", SizeConverter.toReadableSize(Long.MAX_VALUE, false, true, 2));
        assertThrows(ArithmeticException.class, () -> SizeConverter.toReadableSize(Long.MIN_VALUE));
    }

    @Test
    void validatesPrecision() {
        assertThrows(IllegalArgumentException.class, () -> SizeConverter.toReadableSize(1, false, false, -1));
        assertThrows(IllegalArgumentException.class, () -> SizeConverter.toReadableSize(1, false, false, 15));
        assertEquals("1.00000000000000 B", SizeConverter.toReadableSize(1, false, false, 14));
    }
}
