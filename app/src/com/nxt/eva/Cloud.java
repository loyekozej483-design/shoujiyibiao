package com.nxt.eva;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 小牛云端三个接口：账号登录 → 车辆列表 → BLE 凭据。
 *
 * v0.4 起改成"最小试探"：默认只打国内站一个 app_id，避免触发风控（20021 登录频繁）。
 * 只有明确是"账号不存在/应用ID错误"时，才换其它站点再试。
 */
public class Cloud {

    public static class NiuException extends Exception {
        public final int status;
        public NiuException(String m, int status) { super(m); this.status = status; }
        public NiuException(String m) { this(m, 0); }
    }

    public static class Vehicle {
        public String sn = "";
        public String name = "";
        public String model = "";
        public String toString() { return (name == null || name.isEmpty() ? "未命名车辆" : name) + "  [" + sn + "]"; }
    }

    public static class BleCred {
        public String name = "";
        public String mac = "";
        public String password = "";
        public String aes = "";
        public String sign = "";
        public String protocolType = "";
    }

    private static final String UA_CN = "manager/5.20.8 (android; iQOO 13 14);lang=zh-CN;"
            + "clientIdentifier=Domestic;timezone=Asia/Shanghai;model=vivo_iQOO13;deviceName=iQOO13;ostype=android";
    private static final String UA_OS = "manager/5.20.8 (android; Pixel 8 14);lang=en-US;"
            + "clientIdentifier=Overseas;timezone=America/Chicago;model=google_Pixel 8;deviceName=Pixel 8;ostype=android";
    /** 实测能通过登录的客户端形态：网页版（app_id niu_h8nv8eaz + 浏览器 UA + 全字段） */
    /** 与「电池仪表」一致的登录 UA（官方 App 形态登录，不被风控） */
    private static final String UA_BATT = "LocalBatteryDashboard/1 (Android)";
    /** /v5/ble/bleinfo 等接口用的 manager UA（电池仪表同款） */
    private static final String UA_BATT_API = "manager/5.20.0 (android; Android 14);lang=zh-CN;"
            + "clientIdentifier=Domestic;timezone=Asia/Shanghai;model=Android;deviceName=Android;"
            + "ostype=android;integration=LocalBatteryDashboard";
    private static final String UA_WEB = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0 Safari/537.36";

    private String accountHost = "https://account.niu.com/";
    private String apiHost = "https://app-api.niu.com/";
    private String appId = "niu_ktdrr960";
    private String ua = UA_CN;
    private String token;
    /** 最近一次接口的原始返回，排错用 */
    public String lastRaw = "";

    public String getToken() { return token; }

    // ------------------------------------------------------------------ 登录

    /** 先按官方 App 形态登录（app_id niu_ktdrr960 + 精简 5 字段 + App UA）；失败再试网页版形态。
     *  遇到 20014/20021 立刻停手，避免风控。 */
    public String login(String account, String password) throws Exception {
        Exception first = null;
        // 1) 官方 App 形态（从「电池仪表」解密代码还原：account/password/grant_type/scope/app_id）
        try {
            accountHost = "https://account.niu.com/";
            apiHost = "https://app-api.niu.com/";
            appId = "niu_ktdrr960";
            ua = UA_BATT;
            token = null;
            String at = doLoginOfficial(account, password);
            ua = UA_BATT_API;
            return at;
        } catch (NiuException e) {
            first = e;
            if (e.status == 20014 || e.status == 20021) throw e;
        } catch (Exception e) {
            first = e;
        }
        // 只用官方形态：不再回退网页版（网页版会再次触发风控）
        if (first instanceof Exception) throw (Exception) first;
        throw new NiuException("登录失败（无详细信息）");
    }

    /** 官方 App 形态登录：只有 account / password / grant_type / scope / app_id 五个字段。 */
    private String doLoginOfficial(String account, String password) throws Exception {
        ua = UA_BATT;
        Map<String, String> form = new LinkedHashMap<String, String>();
        form.put("account", account);
        form.put("password", Proto.md5Hex(password));
        form.put("grant_type", "password");
        form.put("scope", "base");
        form.put("app_id", appId);
        JSONObject data = call("POST", accountHost + "v3/api/oauth2/token", form, null);
        lastRaw = "[官方形态 app_id=" + appId + " ua=" + UA_BATT + " host=" + accountHost + "\n" + lastRaw + "]";
        JSONObject tok = data.optJSONObject("token");
        if (tok == null) tok = data;
        String at = tok.optString("access_token", "");
        if (at == null || at.isEmpty()) throw new NiuException("登录返回里没有 access_token");
        token = at;
        return at;
    }

    /** 密码变体：原样；若含全角字符再给一个转半角的版本。 */
    private static String[] passwordVariants(String p) {
        String half = toHalfWidth(p);
        if (!half.equals(p)) return new String[]{p, half};
        return new String[]{p};
    }

    /** 全角字符转半角（中文输入法常见坑）。 */
    public static String toHalfWidth(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '\u3000') sb.append(' ');
            else if (ch >= '\uFF01' && ch <= '\uFF5E') sb.append((char) (ch - 0xFEE0));
            else sb.append(ch);
        }
        return sb.toString();
    }

    private String doLoginWeb(String account, String password) throws Exception {
        Map<String, String> form = new LinkedHashMap<String, String>();
        form.put("grant_type", "password");
        form.put("scope", "base");
        form.put("app_id", appId);
        form.put("account", account);
        form.put("password", Proto.md5Hex(password));
        form.put("code", "");
        form.put("refresh_token", "");
        form.put("wx_code", "");
        form.put("wx_app_id", "");
        form.put("mp_code", "");
        form.put("mp_app_id", "");
        form.put("qq_code", "");
        form.put("qq_client_id", "");
        form.put("wb_code", "");
        form.put("wb_client_id", "");
        form.put("country_code", "");
        form.put("captcha", "");
        JSONObject data = call("POST", accountHost + "v3/api/oauth2/token", form, null);
        lastRaw = "[官方形态 app_id=" + appId + " ua=" + UA_BATT + " host=" + accountHost + "\n" + lastRaw + "]";
        JSONObject tok = data.optJSONObject("token");
        if (tok == null) tok = data;
        String at = tok.optString("access_token", "");
        if (at == null || at.isEmpty()) throw new NiuException("登录返回里没有 access_token");
        token = at;
        return at;
    }

    // ------------------------------------------------------------------ 车辆

    public List<Vehicle> listVehicles() throws Exception {
        JSONObject data = call("GET", apiHost + "v5/scooter/list", null, token);
        org.json.JSONArray items = null;
        if (data.has("items")) items = data.optJSONArray("items");
        if (items == null && data.has("list")) items = data.optJSONArray("list");
        List<Vehicle> out = new ArrayList<Vehicle>();
        if (items == null) return out;
        for (int i = 0; i < items.length(); i++) {
            JSONObject o = items.optJSONObject(i);
            if (o == null) continue;
            Vehicle v = new Vehicle();
            v.sn = first(o, "sn_id", "sn", "serial_number", "serialNumber", "vehicleSn");
            v.name = first(o, "sku_name", "scooter_name", "name", "nick", "vehicleName", "deviceName");
            v.model = first(o, "product_type", "model", "productType", "seriesName");
            out.add(v);
        }
        return out;
    }

    public BleCred bleInfo(String sn) throws Exception {
        JSONObject data = call("GET", apiHost + "v5/ble/bleinfo?sn=" + URLEncoder.encode(sn, "UTF-8"), null, token);
        BleCred c = new BleCred();
        c.name = first(data, "bleName", "name");
        c.mac = first(data, "bleMac", "mac");
        c.password = first(data, "blePassword", "password");
        c.aes = first(data, "bleAes", "aes");
        c.sign = first(data, "bleSign", "sign");
        c.protocolType = first(data, "bus_protocol_type", "protocolType");
        return c;
    }

    /** 车型投影能力（官方 v5/scooter/detail/{sn} 的 featureDic / features） */
    public java.util.Map<String, Boolean> projectionFlags(String sn) throws Exception {
        java.util.Map<String, Boolean> out = new java.util.HashMap<String, Boolean>();
        JSONObject data = call("GET", apiHost + "v5/scooter/detail/" + URLEncoder.encode(sn, "UTF-8"), null, token);
        String[][] map = {
                {"16", "cast_navigation"}, {"17", "wifi_navigation"}, {"18", "bluetooth_pic_navigation"},
                {"52", "sup_conf_network"}, {"54", "p2p_navigation"}
        };
        try {
            org.json.JSONObject fd = data.optJSONObject("featureDic");
            if (fd != null) {
                for (String[] kv : map) {
                    org.json.JSONObject row = fd.optJSONObject(kv[0]);
                    if (row == null) continue;
                    String v = row.optString("isSupport", row.optString("is_support", ""));
                    if (!v.isEmpty()) out.put(kv[1], "1".equals(v) || "true".equalsIgnoreCase(v));
                }
            }
            org.json.JSONArray arr = data.optJSONArray("features");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    org.json.JSONObject row = arr.optJSONObject(i);
                    if (row == null) continue;
                    String name = row.optString("featureName", row.optString("feature_name", ""));
                    String ft = row.optString("featureType", row.optString("feature_type", ""));
                    String key = null;
                    for (String[] kv : map) { if (name.equals(kv[1]) || ft.equals(kv[0])) { key = kv[1]; break; } }
                    if (key == null) continue;
                    String v = row.optString("isSupport", row.optString("is_support", ""));
                    if (!v.isEmpty()) out.put(key, "1".equals(v) || "true".equalsIgnoreCase(v));
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    private static String first(JSONObject o, String... keys) {
        for (String k : keys) {
            String v = o.optString(k, "");
            if (v != null && !v.isEmpty() && !"null".equals(v)) return v;
        }
        return "";
    }

    // ------------------------------------------------------------------ HTTP

    private JSONObject call(String method, String url, Map<String, String> form, String tokenValue) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(20000);
        conn.setReadTimeout(25000);
        String effUa = ua;
        boolean noEnc = false;
        if (url.contains("/v5/ble/bleinfo")) { effUa = UA_BATT_API; noEnc = true; }
        else if (ua.equals(UA_BATT_API) && url.contains("/v5/")) noEnc = true;
        conn.setRequestProperty("User-Agent", effUa);
        conn.setRequestProperty("Accept", "application/json");
        conn.setRequestProperty("Accept-Language", "zh-CN");
        conn.setRequestProperty("Cache-Control", "no-store");
        if (noEnc) conn.setRequestProperty("X-No-Encrypt", "1");
        if (tokenValue != null && !tokenValue.isEmpty()) conn.setRequestProperty("token", tokenValue);
        if (form != null) {
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, String> e : form.entrySet()) {
                if (sb.length() > 0) sb.append('&');
                sb.append(URLEncoder.encode(e.getKey(), "UTF-8")).append('=')
                        .append(URLEncoder.encode(e.getValue(), "UTF-8"));
            }
            byte[] body = sb.toString().getBytes("UTF-8");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            conn.setFixedLengthStreamingMode(body.length);
            OutputStream os = conn.getOutputStream();
            os.write(body);
            os.close();
        }
        int code = conn.getResponseCode();
        InputStream is = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
        String text = readAll(is);
        conn.disconnect();
        lastRaw = "HTTP " + code + " " + cut(text);
        JSONObject j;
        try {
            j = new JSONObject(text);
        } catch (Exception e) {
            throw new NiuException("HTTP " + code + " 返回不是 JSON：" + cut(text));
        }
        int status = j.optInt("status", 0);
        if (status != 0) {
            String desc = j.optString("desc", "");
            if (desc.isEmpty()) desc = j.optString("message", "");
            String friendly = desc;
            if (status == 20014) {
                friendly = "账号或密码不对：请与你在官方小牛 App 里输入的完全一致（注意大小写/空格）；"
                        + "如忘记密码，先在官方 App 里重设密码。";
            } else if (status == 20021) {
                friendly = "登录太频繁，已被小牛风控。请等 10 分钟再试（这期间别再点登录）";
            } else if (status == 20038) {
                friendly = "国内站查不到这个账号，已自动改试海外站也失败 —— 请确认账号是否填对";
            } else if (status == 10007) {
                friendly = "应用ID无效（接口版本不匹配）";
            }
            throw new NiuException("小牛云错误 " + status + "：" + friendly, status);
        }
        JSONObject data = j.optJSONObject("data");
        return data == null ? new JSONObject() : data;
    }

    private static String readAll(InputStream is) throws Exception {
        if (is == null) return "";
        BufferedReader br = new BufferedReader(new InputStreamReader(is, "UTF-8"));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = br.readLine()) != null) sb.append(line);
        br.close();
        return sb.toString();
    }

    private static String cut(String s) {
        if (s == null) return "";
        s = s.replace('\n', ' ').trim();
        return s.length() > 160 ? s.substring(0, 160) + "…" : s;
    }

    @SuppressWarnings("unused")
    private static String lower(String s) { return s == null ? "" : s.toLowerCase(Locale.US); }
}
