package com.velleagle.ctsonnet.race;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * AI ドライバーの名前。すべて架空の名前。
 */
public final class DriverNames {

    private static final String[] NAMES = {
            "R. Hayami", "E. Lindqvist", "M. Duarte", "T. Kurose", "A. Moreau", "J. Okafor",
            "K. Varga", "S. Brennan", "N. Shiraki", "L. Fontaine", "D. Kowal", "H. Ishizaka",
            "P. Navarro", "C. Whitfield", "Y. Amano", "B. Halvorsen", "G. Rinaldi", "F. Ostrowski",
            "I. Takamine", "V. Castellan", "O. Lindgren", "U. Kessler", "W. Ashdown", "Z. Petrovic",
            "S. Mizuhara", "R. Calloway", "K. Tachikawa", "A. Bergstrand", "D. Marchetti", "T. Asagiri",
            "L. Vandermeer", "J. Thornbury", "M. Sakuraba", "E. Delacourt", "N. Farrow", "H. Kanzaki",
            "C. Belmonte", "P. Szabados", "Y. Hoshikawa", "G. Aldridge", "B. Nakatsuka", "F. Lombardo",
            "I. Sorensen", "V. Radovic", "O. Hartwell", "S. Kirishima", "R. Esquivel", "K. Donnelly",
            "A. Tsukishiro", "D. Wexler", "T. Beaumont", "L. Hiiragi", "J. Castellanos", "M. Eriksen",
            "E. Kuzuhara", "N. Prescott", "H. Vasquez", "C. Morishige", "P. Langford", "Y. Shinonome"
    };

    private DriverNames() {
    }

    /**
     * いま走っている AI と重ならない名前を、無作為に 1 つ選ぶ。番号は付けない。
     * 一覧を使い切っていたら、頭文字を付け替えた名前を作る。
     *
     * @param used いま使われている名前
     */
    public static String pick(Set<String> used, Random random) {
        List<String> free = new ArrayList<>();
        for (String name : NAMES) {
            if (!used.contains(name)) {
                free.add(name);
            }
        }
        if (!free.isEmpty()) {
            return free.get(random.nextInt(free.size()));
        }
        String name = NAMES[random.nextInt(NAMES.length)];
        for (int tries = 0; tries < 500 && used.contains(name); tries++) {
            String family = NAMES[random.nextInt(NAMES.length)].substring(1);
            name = (char) ('A' + random.nextInt(26)) + family;
        }
        return name;
    }
}
