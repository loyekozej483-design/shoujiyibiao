package com.nxt.eva;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** 简易 OpenAI/ChatGPT 兼容接口客户端：POST {base}/chat/completions */
public final class Ai {
    public interface Cb {
        void onOk(String text);
        void onErr(String msg);
    }

    private Ai() {}

    public static void ask(final String baseUrl, final String apiKey, final String model,
                           final String userPrompt, final Cb cb) {
        new Thread(() -> {
            try {
                String base = (baseUrl == null || baseUrl.trim().isEmpty()) ? "https://api.openai.com/v1" : baseUrl.trim();
                while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
                // 完整端点（如 Pollinations 的 .../openai）直接用；否则补 /chat/completions
                String endpoint = base.endsWith("/chat/completions") || base.endsWith("/openai") ? base : base + "/chat/completions";
                URL u = new URL(endpoint);
                HttpURLConnection c = (HttpURLConnection) u.openConnection();
                c.setConnectTimeout(15000);
                c.setReadTimeout(90000);
                c.setRequestMethod("POST");
                c.setRequestProperty("Content-Type", "application/json");
                if (apiKey != null && !apiKey.trim().isEmpty()) c.setRequestProperty("Authorization", "Bearer " + apiKey.trim());

                JSONObject body = new JSONObject();
                body.put("model", model);
                JSONArray msgs = new JSONArray();
                JSONObject sys = new JSONObject();
                sys.put("role", "system");
                sys.put("content", "你是「手机仪表」App 里的骑行助手，用简洁中文回答。可以结合给出的车况信息回答；不确定就直说。");
                msgs.put(sys);
                JSONObject usr = new JSONObject();
                usr.put("role", "user");
                usr.put("content", userPrompt);
                msgs.put(usr);
                body.put("messages", msgs);

                byte[] out = body.toString().getBytes(StandardCharsets.UTF_8);
                c.setDoOutput(true);
                c.setFixedLengthStreamingMode(out.length);
                try (OutputStream os = c.getOutputStream()) { os.write(out); }

                int code = c.getResponseCode();
                InputStream is = (code >= 200 && code < 300) ? c.getInputStream() : c.getErrorStream();
                StringBuilder sb = new StringBuilder();
                if (is != null) {
                    try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = br.readLine()) != null) sb.append(line);
                    }
                }
                String resp = sb.toString();
                if (code >= 200 && code < 300) {
                    JSONObject j = new JSONObject(resp);
                    JSONArray ch = j.getJSONArray("choices");
                    String txt = ch.getJSONObject(0).getJSONObject("message").getString("content");
                    new Handler(Looper.getMainLooper()).post(() -> cb.onOk(txt));
                } else {
                    String em = resp;
                    try { em = new JSONObject(resp).optJSONObject("error").optString("message", resp); } catch (Exception ignored) {}
                    if (em.length() > 300) em = em.substring(0, 300);
                    final String m = "HTTP " + code + "：" + em;
                    new Handler(Looper.getMainLooper()).post(() -> cb.onErr(m));
                }
            } catch (Exception e) {
                final String m = e.toString();
                new Handler(Looper.getMainLooper()).post(() -> cb.onErr(m));
            }
        }).start();
    }
}
