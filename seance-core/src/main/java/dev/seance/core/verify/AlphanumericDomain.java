package dev.seance.core.verify;

import java.util.Random;

/** Lines for a {@code PIC X(n)} target: printable ASCII (0x20 to 0x7E), at most n characters. */
final class AlphanumericDomain {

    private final int length;

    AlphanumericDomain(int length) {
        this.length = length;
    }

    String line(Random random) {
        if (random.nextBoolean()) {
            return switch (random.nextInt(4)) {
                case 0 -> "";
                case 1 -> text(random, length);
                case 2 -> " ".repeat(length);
                default -> {
                    int k = random.nextInt(length);
                    int spaces = 1 + random.nextInt(length - k);
                    yield text(random, k) + " ".repeat(spaces);
                }
            };
        }
        return text(random, random.nextInt(length + 1));
    }

    private static String text(Random random, int count) {
        StringBuilder sb = new StringBuilder(count);
        for (int i = 0; i < count; i++) {
            sb.append((char) (0x20 + random.nextInt(95)));
        }
        return sb.toString();
    }
}