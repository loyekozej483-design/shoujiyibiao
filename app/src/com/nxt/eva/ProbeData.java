package com.nxt.eva;

/**
 * 黑盒探测：构造合成的 010D 路线点数据，用来反推仪表的地图编码。
 * 1201 块格式：12 01 | 01 | 01 | 00 | u24(值) | 8 字节 0
 * 1202 块格式：12 02 | 01 | 01 | 01 | R G B | u32 | u16 | u16
 */
public final class ProbeData {

    /** 探测点数量 */
    public static final int N = 20;

    /** 取第 i 个 1201 块（合成值） */
    public static String chunk1201(int i) {
        int v = i * 2000;                       // 让值线性增长，看仪表画什么
        return "1201" + "0101" + "00" + hex(v, 3) + "0000000000000000";
    }

    /** 取第 i 个 1202 块（合成值） */
    public static String chunk1202(int i) {
        int v = i * 1000;
        return "1202" + "0101" + "01" + "5900FF" + hex(v, 4) + "0001" + "0000";
    }

    private static String hex(int v, int bytes) {
        StringBuilder sb = new StringBuilder();
        for (int k = bytes - 1; k >= 0; k--) {
            sb.append(String.format("%02X", (v >> (8 * k)) & 0xFF));
        }
        return sb.toString();
    }
}
