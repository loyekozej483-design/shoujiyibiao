package com.nxt.eva;

import java.security.MessageDigest;
import java.util.Locale;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

/**
 * 小牛 BLE 协议的底层工具：hex、累加和、CRC16、AES-128-ECB、MD5。
 * 协议细节来自开源项目 niu-kqi（MIT），并用本机抓包 239 帧验证过校验算法。
 */
public final class Proto {

    private Proto() {}

    public static byte[] unhex(byte[] hex) {
        return unhex(new String(hex));
    }

    public static byte[] unhex(String s) {
        s = s.replace(" ", "").replace("\n", "");
        int n = s.length() / 2;
        byte[] out = new byte[n];
        for (int i = 0; i < n; i++) {
            out[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    public static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(String.format(Locale.US, "%02X", x));
        return sb.toString();
    }

    public static String hex(byte[] b, int off, int len) {
        StringBuilder sb = new StringBuilder(len * 2);
        for (int i = off; i < off + len && i < b.length; i++) sb.append(String.format(Locale.US, "%02X", b[i]));
        return sb.toString();
    }

    /** 20 字节帧的校验：前 19 字节累加取低 8 位。 */
    public static String checksum(String bodyHex) {
        byte[] b = unhex(bodyHex);
        int sum = 0;
        for (byte x : b) sum += (x & 0xFF);
        return String.format(Locale.US, "%02x", sum & 0xFF);
    }

    public static boolean csOk(String frame) {
        if (frame == null || frame.length() < 4) return false;
        return frame.substring(frame.length() - 2).toLowerCase(Locale.US)
                .equals(checksum(frame.substring(0, frame.length() - 2)));
    }

    /** 反射 CRC-16：poly 0xA1E8，init 0xFFFF，无末尾异或（协议里那个 crc16）。 */
    public static int crc16(byte[] data) {
        int[] table = new int[256];
        for (int i = 0; i < 256; i++) {
            int c = i;
            for (int k = 0; k < 8; k++) c = ((c & 1) != 0) ? ((c >> 1) ^ 0xA1E8) : (c >> 1);
            table[i] = c & 0xFFFF;
        }
        int crc = 0xFFFF;
        for (byte b : data) crc = ((crc >> 8) ^ table[(b ^ crc) & 0xFF]) & 0xFFFF;
        return crc & 0xFFFF;
    }

    public static String crc16Hex(byte[] data) {
        return String.format(Locale.US, "%04x", crc16(data));
    }

    /** AES key 规则：16 字符 → ASCII 字节；32 hex 字符 → 16 字节密钥。 */
    static byte[] aesKey(String key) {
        if (key.length() == 16) return key.getBytes(java.nio.charset.Charset.forName("UTF-8"));
        if (key.length() == 32) return unhex(key);
        throw new IllegalArgumentException("AES key 长度必须是 16 字符或 32 hex：" + key.length());
    }

    public static String aesEnc(String hex32, String key) {
        if (key == null || key.isEmpty()) return hex32;
        try {
            Cipher c = Cipher.getInstance("AES/ECB/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(aesKey(key), "AES"));
            return hex(c.doFinal(unhex(hex32)));
        } catch (Exception e) {
            throw new RuntimeException("AES 加密失败: " + e, e);
        }
    }

    public static String aesDec(String hex32, String key) {
        if (key == null || key.isEmpty()) return hex32;
        try {
            Cipher c = Cipher.getInstance("AES/ECB/NoPadding");
            c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(aesKey(key), "AES"));
            return hex(c.doFinal(unhex(hex32)));
        } catch (Exception e) {
            throw new RuntimeException("AES 解密失败: " + e, e);
        }
    }

    public static String md5Hex(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            // 重要：小牛登录接口要求【小写】MD5；hex() 输出大写，这里必须转小写
            return hex(md.digest(s.getBytes("UTF-8"))).toLowerCase(Locale.US);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    /** 用会话密钥解一帧（6..len-2 是 16 字节密文）。 */
    public static String decryptBody(String frame, String key) {
        return aesDec(frame.substring(6, frame.length() - 2), key);
    }

    /** 拼一帧：header + index + AES(明文) + 校验和。 */
    public static String buildFrame(String header, int index, String plainHex, String key) {
        String body = header + String.format(Locale.US, "%02x", index) + aesEnc(plainHex, key);
        return body + checksum(body);
    }

    /** 已经是密文的帧：hdr3 是 "013401" 这种 header+index 三字节。 */
    public static String buildFrameHex(String hdr3, String encHex) {
        String body = hdr3 + encHex;
        return body + checksum(body);
    }
}
