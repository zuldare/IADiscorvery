package demo.core;

import java.util.List;

import demo.util.Helper;

public class OrderProcessor {

    public int simple() {
        return Helper.one();
    }

    // cyclo esperado: 5 (1 + 4 ramas), parametros: 6
    public String classify(int a, int b, int c, int d, int e, int f) {
        if (a > 0) {
            return "a";
        } else if (b > 0) {
            return "b";
        } else if (c > 0) {
            return "c";
        } else if (d > 0) {
            return "d";
        }
        return String.valueOf(e + f);
    }

    // anidamiento esperado: 4 (for > if > for > if), cyclo: 5
    public int nested(List<List<Integer>> matrix) {
        int total = 0;
        for (List<Integer> row : matrix) {
            if (row != null) {
                for (Integer cell : row) {
                    if (cell != null) {
                        total += cell;
                    }
                }
            }
        }
        return total;
    }

    // cyclo esperado: 11 (1 + 10 ifs) -> warn
    public int complex(int n) {
        int r = 0;
        if (n == 1) r += 1;
        if (n == 2) r += 2;
        if (n == 3) r += 3;
        if (n == 4) r += 4;
        if (n == 5) r += 5;
        if (n == 6) r += 6;
        if (n == 7) r += 7;
        if (n == 8) r += 8;
        if (n == 9) r += 9;
        if (n == 10) r += 10;
        return r;
    }

    // bloque duplicado con Helper.duplicatedTwin
    public String duplicatedOriginal(String input) {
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
