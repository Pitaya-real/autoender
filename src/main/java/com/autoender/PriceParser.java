package com.autoender;

import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.LoreComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Đọc giá từ lore của vật phẩm trong /ah. Hỗ trợ: 1500, 1,500, 1.5k, 2M ... */
public final class PriceParser {
    private static final Pattern DOLLAR = Pattern.compile("\\$\\s*([0-9][0-9.,]*)\\s*([kKmMbBtT])?");
    private static final Pattern KEYWORD = Pattern.compile("(?i)(?:price|giá|gia|cost)[^0-9]*([0-9][0-9.,]*)\\s*([kKmMbBtT])?");
    private static final Pattern AMOUNT = Pattern.compile("^\\s*\\$?\\s*([0-9][0-9.,]*)\\s*([kKmMbBtT])?\\s*$");

    private PriceParser() {}

    public static OptionalLong fromStack(ItemStack st) {
        List<String> lines = new ArrayList<>();
        LoreComponent lore = st.get(DataComponentTypes.LORE);
        if (lore != null) for (Text t : lore.lines()) lines.add(t.getString());
        for (String l : lines) {
            OptionalLong v = match(DOLLAR, l);
            if (v.isPresent()) return v;
        }
        for (String l : lines) {
            OptionalLong v = match(KEYWORD, l);
            if (v.isPresent()) return v;
        }
        return OptionalLong.empty();
    }

    /** Dùng cho ô nhập trong GUI: "1500", "1.5k", "2m". */
    public static OptionalLong parseAmount(String s) {
        Matcher m = AMOUNT.matcher(s == null ? "" : s);
        if (!m.matches()) return OptionalLong.empty();
        return number(m.group(1), m.group(2));
    }

    /** Lấy số tiền đứng sau ký hiệu $ đầu tiên trong một dòng chat, ví dụ "... for $ 9.9K". */
    public static OptionalLong parseDollar(String raw) { return match(DOLLAR, raw); }

    private static OptionalLong match(Pattern p, String raw) {
        if (raw == null) return OptionalLong.empty();
        String s = Formatting.strip(raw);
        if (s == null) return OptionalLong.empty();
        Matcher m = p.matcher(s);
        if (m.find()) return number(m.group(1), m.group(2));
        return OptionalLong.empty();
    }

    private static OptionalLong number(String num, String suffix) {
        try {
            String n = num.replaceAll("[.,]+$", "");
            int dots = n.length() - n.replace(".", "").length();
            int commas = n.length() - n.replace(",", "").length();
            if (commas > 0 && dots > 0) {
                if (n.lastIndexOf('.') > n.lastIndexOf(',')) n = n.replace(",", "");
                else n = n.replace(".", "").replace(',', '.');
            } else if (commas > 0) {
                if (commas == 1 && n.length() - n.indexOf(',') - 1 != 3) n = n.replace(',', '.');
                else n = n.replace(",", "");
            } else if (dots > 1) {
                n = n.replace(".", "");
            } else if (dots == 1 && suffix == null && n.length() - n.indexOf('.') - 1 == 3) {
                n = n.replace(".", "");
            }
            double v = Double.parseDouble(n);
            if (suffix != null) {
                switch (Character.toLowerCase(suffix.charAt(0))) {
                    case 'k' -> v *= 1e3;
                    case 'm' -> v *= 1e6;
                    case 'b' -> v *= 1e9;
                    case 't' -> v *= 1e12;
                    default -> {}
                }
            }
            return OptionalLong.of(Math.round(v));
        } catch (NumberFormatException e) {
            return OptionalLong.empty();
        }
    }
}
