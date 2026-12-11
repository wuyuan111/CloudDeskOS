package util;

import java.security.MessageDigest;

/**
 * 密码加密工具：MD5 加盐（盐值 + 位置重排），课程参考项目同款思路。
 */
public class MD5Util {

    private static String string2MD5(String inStr) {
        try {
            MessageDigest md5 = MessageDigest.getInstance("MD5");
            byte[] byteArray = inStr.getBytes();
            byte[] md5Bytes = md5.digest(byteArray);
            StringBuilder hex = new StringBuilder();
            for (byte b : md5Bytes) {
                int val = ((int) b) & 0xff;
                if (val < 16) hex.append("0");
                hex.append(Integer.toHexString(val));
            }
            return hex.toString();
        } catch (Exception e) {
            return "";
        }
    }

    /** 加盐 MD5：首字符前后插盐再散列 */
    public static String encode(String inStr) {
        if (inStr == null || inStr.isEmpty()) return "";
        String xy = "clouddesk";
        String f = inStr.substring(0, 1);
        String l = inStr.substring(1);
        return string2MD5(f + xy + l);
    }
}
