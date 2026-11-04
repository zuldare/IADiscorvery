package demo.util;

import demo.core.OrderProcessor;

public final class Helper {

    private Helper() {
    }

    public static int one() {
        return 1;
    }

    public static int viaProcessor() {
        return new OrderProcessor().simple();
    }

    // bloque duplicado con OrderProcessor.duplicatedOriginal
    public static String duplicatedTwin(String input) {
        StringBuilder sb = new StringBuilder();
        String trimmed = input.trim();
        String upper = trimmed.toUpperCase();
        String lower = trimmed.toLowerCase();
        sb.append("upper=").append(upper).append(';');
        sb.append("lower=").append(lower).append(';');
        sb.append("length=").append(trimmed.length()).append(';');
        sb.append("first=").append(trimmed.isEmpty() ? '-' : trimmed.charAt(0)).append(';');
        sb.append("hash=").append(trimmed.hashCode()).append(';');
        sb.append("reversed=").append(new StringBuilder(trimmed).reverse()).append(';');
        sb.append("words=").append(trimmed.split("\\s+").length).append(';');
        return sb.toString();
    }
}
