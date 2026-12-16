package org.openbullet.rurilib.values;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

/** Locale-independent size formatting compatible with RuriLib's .NET formatter. */
public final class SizeConverter {
    private static final String[] PREFIXES = {"", "K", "M", "G", "T", "P", "E"};
    private static final MathContext CUSTOM_FORMAT = new MathContext(15, RoundingMode.HALF_EVEN);

    private SizeConverter() {}

    public static String toReadableSize(long byteCount) {
        return toReadableSize(byteCount, false, false, 2);
    }

    /**
     * Selects the prefix by byte count before converting to bits.
     * @param decimalPlaces number of fractional digits, from 0 to 14
     * @throws ArithmeticException if the absolute byte count overflows a signed long
     * @throws IllegalArgumentException if decimalPlaces is outside the supported range
     */
    public static String toReadableSize(long byteCount, boolean outputBits, boolean binaryUnit, int decimalPlaces) {
        if (decimalPlaces < 0 || decimalPlaces > 14) {
            throw new IllegalArgumentException("decimalPlaces must be between 0 and 14");
        }
        String unit = outputBits ? "bit" : "B";
        if (byteCount == 0) {
            return "0 " + unit;
        }

        long bytes = Math.absExact(byteCount);
        int base = binaryUnit ? 1024 : 1000;
        int place = (int) (Math.log(bytes) / Math.log(base));
        double value = bytes / Math.pow(base, place);

        // .NET rounds to even at one extra digit before applying the bit multiplier.
        double scale = Math.pow(10, decimalPlaces + 1);
        double rounded = Math.rint(value * scale) / scale;
        double signed = Math.copySign(rounded * (outputBits ? 8 : 1), byteCount);

        // Custom .NET double formats round to 15 significant digits using ties to even, then round ties away from zero.
        String number = new BigDecimal(signed, CUSTOM_FORMAT)
                .setScale(decimalPlaces, RoundingMode.HALF_UP)
                .toPlainString();
        String prefix = PREFIXES[place] + (binaryUnit && place > 0 ? "i" : "");
        return number + " " + prefix + unit;
    }
}
