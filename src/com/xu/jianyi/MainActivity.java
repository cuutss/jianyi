package com.xu.jianyi;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 简译：中 / 英 / 日互译，无广告、无账号。
 * 翻译走微软 Edge 浏览器自带翻译的公开端点（免密钥）。
 * 该端点是非官方的，哪天失效了软件会明确报错，不会装死。
 */
public class MainActivity extends Activity {

    // 语言代码：微软端点用的写法
    private static final String[] SRC_CODES = {"auto", "zh-Hans", "en", "ja"};
    private static final String[] SRC_NAMES = {"自动检测", "中文", "English", "日本語"};
    private static final String[] DST_CODES = {"zh-Hans", "en", "ja"};
    private static final String[] DST_NAMES = {"中文", "English", "日本語"};

    private static final String ENDPOINT =
            "https://edge.microsoft.com/translate/translatetext";
    private static final String UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 Edg/131.0.0.0";

    private int srcIndex = 0;   // 默认自动
    private int dstIndex = 0;   // 默认中文

    private EditText input;
    private TextView output;
    private TextView status;
    private TextView charCount;
    private LinearLayout historyBox;
    private Button srcBtn;
    private Button dstBtn;
    private Button clearBtn;
    private final List<Button> outActionButtons = new ArrayList<>();

    private final Handler handler = new Handler(Looper.getMainLooper());
    // 用缓存线程池：旧请求还没回来时，新请求不用排队等它（结果按序号只认最新一次）
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private Runnable pendingTranslate;
    private int requestSeq = 0;
    private String lastRequestedKey = "";
    private TextToSpeech tts;
    private boolean ttsReady = false;

    // 颜色（按深浅色模式切换）
    private boolean dark;
    private int cBg, cSurface, cText, cMuted, cAccent, cBorder, cOutputBg;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        dark = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        if (dark) {
            cBg = Color.parseColor("#101414");
            cSurface = Color.parseColor("#1B2120");
            cOutputBg = Color.parseColor("#16302B");
            cText = Color.parseColor("#EEEEEE");
            cMuted = Color.parseColor("#9E9E9E");
            cAccent = Color.parseColor("#14B8A6");
            cBorder = Color.parseColor("#2A3331");
        } else {
            cBg = Color.parseColor("#F4F6F5");
            cSurface = Color.WHITE;
            cOutputBg = Color.parseColor("#E3F0EC");
            cText = Color.parseColor("#1A1A1A");
            cMuted = Color.parseColor("#757575");
            cAccent = Color.parseColor("#0F766E");
            cBorder = Color.parseColor("#E2E8E6");
        }

        SharedPreferences prefs = getSharedPreferences("jianyi", MODE_PRIVATE);
        srcIndex = prefs.getInt("src", 0);
        dstIndex = prefs.getInt("dst", 0);

        setContentView(buildUi());
        refreshLangBar();
        renderHistory();

        handleIncomingText(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingText(intent);
    }

    /** 其他 App 选中文字 / 分享过来的文字，直接填好并翻译。 */
    private void handleIncomingText(Intent intent) {
        if (intent == null) return;
        String text = null;
        if (Intent.ACTION_PROCESS_TEXT.equals(intent.getAction())) {
            CharSequence cs = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT);
            if (cs != null) text = cs.toString();
        } else if (Intent.ACTION_SEND.equals(intent.getAction())) {
            text = intent.getStringExtra(Intent.EXTRA_TEXT);
        }
        if (text != null && !text.trim().isEmpty()) {
            String detected = detect(text);
            // 外文默认译成中文，中文默认译成英文
            dstIndex = "zh-Hans".equals(detected) ? 1 : 0;
            srcIndex = 0;
            refreshLangBar();
            input.setText(text.trim());
            input.setSelection(input.getText().length());
            translateNow();
        }
    }

    // ---------- 界面 ----------

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable rounded(int fill, int stroke) {
        return roundedR(fill, stroke, 14);
    }

    private GradientDrawable roundedR(int fill, int stroke, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radiusDp));
        if (stroke != 0) d.setStroke(dp(1), stroke);
        return d;
    }

    /** 大圆角卡片容器（输入/译文共用）。 */
    private LinearLayout card(int fill) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(16), dp(16), dp(8));
        c.setBackground(roundedR(fill, cBorder, 20));
        c.setElevation(dp(2));
        return c;
    }

    private View divider() {
        View v = new View(this);
        v.setBackgroundColor(cBorder);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        lp.setMargins(0, dp(12), 0, dp(4));
        v.setLayoutParams(lp);
        return v;
    }

    private TextView label(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(13);
        t.setTextColor(cMuted);
        t.setPadding(dp(2), dp(14), 0, dp(6));
        return t;
    }

    /** 语言栏两侧的语言名按钮，点开是选择列表。 */
    private Button langButton() {
        Button b = new Button(this);
        b.setTextSize(16);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setAllCaps(false);
        b.setTextColor(cText);
        b.setBackgroundColor(Color.TRANSPARENT);
        b.setMinHeight(dp(52));
        b.setPadding(dp(4), 0, dp(4), 0);
        b.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return b;
    }

    /** 卡片底部的文字操作按钮（粘贴/复制/朗读等）。 */
    private Button smallButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(14);
        b.setAllCaps(false);
        b.setTextColor(cAccent);
        b.setBackgroundColor(Color.TRANSPARENT);
        b.setMinHeight(dp(48));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(6), 0, dp(6), 0);
        b.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return b;
    }

    private View buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(cBg);
        scroll.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(20), dp(16), dp(32));
        scroll.addView(root);

        // 头部：只有标题，不堆营销文案
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(2), 0, 0, dp(16));
        TextView title = new TextView(this);
        title.setText("简译");
        title.setTextSize(28);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(cText);
        header.addView(title);
        root.addView(header);


        // 语言栏：谷歌翻译/Papago 的经典排法——顶部一条，源语言 ⇄ 目标语言，
        // 中间是圆形互换按钮（视觉锚点），点语言名弹出选择列表。
        LinearLayout langBar = new LinearLayout(this);
        langBar.setOrientation(LinearLayout.HORIZONTAL);
        langBar.setGravity(Gravity.CENTER_VERTICAL);
        langBar.setPadding(dp(6), dp(6), dp(6), dp(6));
        langBar.setBackground(roundedR(cSurface, cBorder, 20));
        langBar.setElevation(dp(2));

        srcBtn = langButton();
        srcBtn.setOnClickListener(v -> pickLanguage(true));
        langBar.addView(srcBtn);

        Button swap = new Button(this);
        swap.setText("⇄");
        swap.setTextSize(20);
        swap.setTypeface(Typeface.DEFAULT_BOLD);
        swap.setTextColor(Color.WHITE);
        swap.setAllCaps(false);
        GradientDrawable oval = new GradientDrawable();
        oval.setShape(GradientDrawable.OVAL);
        oval.setColor(cAccent);
        swap.setBackground(oval);
        swap.setPadding(0, 0, 0, 0);
        LinearLayout.LayoutParams swapLp = new LinearLayout.LayoutParams(dp(48), dp(48));
        swapLp.setMargins(dp(4), 0, dp(4), 0);
        swap.setLayoutParams(swapLp);
        swap.setOnClickListener(v -> doSwap());
        langBar.addView(swap);

        dstBtn = langButton();
        dstBtn.setOnClickListener(v -> pickLanguage(false));
        langBar.addView(dstBtn);
        root.addView(langBar);

        // 输入卡片：大圆角白卡，快捷操作收进卡片底部一行（谷歌新版的做法）
        LinearLayout inputCard = card(cSurface);
        LinearLayout.LayoutParams inputCardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        inputCardLp.setMargins(0, dp(16), 0, 0);
        inputCard.setLayoutParams(inputCardLp);

        input = new EditText(this);
        input.setHint("输入或粘贴要翻译的文字");
        input.setTextSize(19);
        input.setTextColor(cText);
        input.setHintTextColor(cMuted);
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setMinHeight(dp(120));
        input.setLineSpacing(0, 1.3f);
        input.setPadding(0, 0, 0, 0);
        input.setBackgroundColor(Color.TRANSPARENT);
        inputCard.addView(input);

        inputCard.addView(divider());

        LinearLayout inputTools = new LinearLayout(this);
        inputTools.setOrientation(LinearLayout.HORIZONTAL);
        inputTools.setGravity(Gravity.CENTER_VERTICAL);
        Button paste = smallButton("粘贴");
        paste.setOnClickListener(v -> pasteFromClipboard());
        inputTools.addView(paste);
        clearBtn = smallButton("清空");
        clearBtn.setVisibility(View.GONE);
        clearBtn.setOnClickListener(v -> {
            input.setText("");
            setOutput("");
            setStatus("");
        });
        inputTools.addView(clearBtn);
        View spacer = new View(this);
        spacer.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
        inputTools.addView(spacer);
        charCount = new TextView(this);
        charCount.setTextSize(12);
        charCount.setTextColor(cMuted);
        charCount.setPadding(0, 0, dp(4), 0);
        inputTools.addView(charCount);
        inputCard.addView(inputTools);
        root.addView(inputCard);

        // 状态行：显示识别方向 / 翻译中 / 失败原因
        status = new TextView(this);
        status.setTextSize(12);
        status.setTextColor(cMuted);
        status.setPadding(dp(4), dp(10), 0, dp(6));
        root.addView(status);

        // 译文卡片：浅色调底 + 更大字号，让结果比原文更醒目
        LinearLayout outputCard = card(cOutputBg);

        output = new TextView(this);
        output.setHint("译文会显示在这里");
        output.setHintTextColor(cMuted);
        output.setTextSize(20);
        output.setTextColor(cText);
        output.setTextIsSelectable(true);
        output.setMinHeight(dp(110));
        output.setLineSpacing(0, 1.35f);
        outputCard.addView(output);

        outputCard.addView(divider());

        LinearLayout outTools = new LinearLayout(this);
        outTools.setOrientation(LinearLayout.HORIZONTAL);
        outTools.setGravity(Gravity.CENTER_VERTICAL);
        Button copy = smallButton("复制");
        copy.setOnClickListener(v -> copyOutput());
        outTools.addView(copy);
        outActionButtons.add(copy);
        Button speak = smallButton("朗读");
        speak.setOnClickListener(v -> speakOutput());
        outTools.addView(speak);
        outActionButtons.add(speak);
        Button share = smallButton("分享");
        share.setOnClickListener(v -> shareOutput());
        outTools.addView(share);
        outActionButtons.add(share);
        Button retry = smallButton("重译");
        retry.setOnClickListener(v -> {
            lastRequestedKey = "";
            translateNow();
        });
        outTools.addView(retry);
        // 四个按钮等宽均分，避免最后一个被推到卡片边上
        for (int i = 0; i < outTools.getChildCount(); i++) {
            outTools.getChildAt(i).setLayoutParams(new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        outputCard.addView(outTools);
        root.addView(outputCard);

        // 历史记录
        LinearLayout histHead = new LinearLayout(this);
        histHead.setOrientation(LinearLayout.HORIZONTAL);
        histHead.setGravity(Gravity.CENTER_VERTICAL);
        TextView histTitle = label("历史记录（只存在本机）");
        histTitle.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        histHead.addView(histTitle);
        Button clearHist = new Button(this);
        clearHist.setText("清空");
        clearHist.setTextSize(13);
        clearHist.setAllCaps(false);
        clearHist.setTextColor(cMuted);
        clearHist.setBackgroundColor(Color.TRANSPARENT);
        clearHist.setOnClickListener(v -> {
            getSharedPreferences("jianyi", MODE_PRIVATE).edit().remove("history").apply();
            renderHistory();
        });
        histHead.addView(clearHist);
        root.addView(histHead);

        historyBox = new LinearLayout(this);
        historyBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(historyBox);

        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                charCount.setText(s.length() + " 字");
                clearBtn.setVisibility(
                        s.toString().trim().isEmpty() ? View.GONE : View.VISIBLE);
                if (s.toString().trim().isEmpty()) {
                    setOutput("");
                    setStatus("");
                } else {
                    scheduleTranslate(900);
                }
            }
        });

        setOutput("");
        return scroll;
    }

    private void refreshLangBar() {
        if (srcBtn != null) srcBtn.setText(SRC_NAMES[srcIndex] + " ▼");
        if (dstBtn != null) dstBtn.setText(DST_NAMES[dstIndex] + " ▼");
    }

    private void pickLanguage(boolean isSource) {
        String[] names = isSource ? SRC_NAMES : DST_NAMES;
        int current = isSource ? srcIndex : dstIndex;
        new AlertDialog.Builder(this)
                .setTitle(isSource ? "源语言" : "目标语言")
                .setSingleChoiceItems(names, current, (dialog, which) -> {
                    if (isSource) srcIndex = which;
                    else dstIndex = which;
                    saveLang();
                    refreshLangBar();
                    dialog.dismiss();
                    scheduleTranslate(0);
                })
                .show();
    }

    /** 设置译文，并同步复制/朗读/分享按钮的可用状态。 */
    private void setOutput(String text) {
        output.setText(text);
        boolean has = text != null && !text.isEmpty();
        for (Button b : outActionButtons) {
            b.setEnabled(has);
            b.setAlpha(has ? 1f : 0.35f);
        }
    }

    private void shareOutput() {
        String out = output.getText().toString();
        if (out.isEmpty()) return;
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TEXT, out);
        startActivity(Intent.createChooser(intent, "分享译文"));
    }

    private void saveLang() {
        getSharedPreferences("jianyi", MODE_PRIVATE).edit()
                .putInt("src", srcIndex).putInt("dst", dstIndex).apply();
    }

    private void doSwap() {
        String out = output.getText().toString().trim();
        // 源语言是“自动”时，按当前输入检测出的语言互换
        String curSrc = srcIndex == 0
                ? detect(input.getText().toString())
                : SRC_CODES[srcIndex];
        String curDst = DST_CODES[dstIndex];
        srcIndex = indexOf(SRC_CODES, curDst);
        dstIndex = indexOf(DST_CODES, curSrc);
        if (srcIndex < 0) srcIndex = 0;
        if (dstIndex < 0) dstIndex = 0;
        saveLang();
        refreshLangBar();
        if (!out.isEmpty()) {
            input.setText(out);
            input.setSelection(input.getText().length());
        }
        translateNow();
    }

    private int indexOf(String[] arr, String v) {
        for (int i = 0; i < arr.length; i++) if (arr[i].equals(v)) return i;
        return -1;
    }

    private void setStatus(String s) {
        status.setText(s);
    }

    // ---------- 语言检测（按文字系统，够用且零延迟） ----------

    static String detect(String text) {
        int kana = 0, han = 0, latin = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if ((c >= 0x3040 && c <= 0x30FF) || (c >= 0x31F0 && c <= 0x31FF)) kana++;
            else if (c >= 0x4E00 && c <= 0x9FFF) han++;
            else if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')) latin++;
        }
        if (kana > 0) return "ja";
        if (han > 0 && han * 2 >= latin) return "zh-Hans";
        if (latin > 0) return "en";
        if (han > 0) return "zh-Hans";
        return "en";
    }

    private String langName(String code) {
        switch (code) {
            case "zh-Hans": return "中文";
            case "ja": return "日本語";
            default: return "English";
        }
    }

    // ---------- 翻译 ----------

    private void scheduleTranslate(long delayMs) {
        if (pendingTranslate != null) handler.removeCallbacks(pendingTranslate);
        pendingTranslate = this::translateNow;
        handler.postDelayed(pendingTranslate, delayMs);
    }

    private void translateNow() {
        final String text = input.getText().toString().trim();
        if (text.isEmpty()) return;

        String src = srcIndex == 0 ? detect(text) : SRC_CODES[srcIndex];
        String dst = DST_CODES[dstIndex];

        if (src.equals(dst)) {
            if (srcIndex == 0) {
                // 自动检测和目标撞了：自动把目标切到另一种语言
                dstIndex = "zh-Hans".equals(src) ? 1 : 0;
                dst = DST_CODES[dstIndex];
                saveLang();
                refreshLangBar();
            } else {
                setStatus("源语言和目标语言相同，不用翻译");
                setOutput(text);
                return;
            }
        }

        final String fSrc = src, fDst = dst;
        String key = fSrc + ">" + fDst + ":" + text;
        if (key.equals(lastRequestedKey)) return;
        lastRequestedKey = key;

        final int seq = ++requestSeq;
        setStatus("翻译中…（" + langName(fSrc) + " → " + langName(fDst) + "）");

        executor.execute(() -> {
            try {
                String result = translateLong(text, fSrc, fDst);
                handler.post(() -> {
                    if (seq != requestSeq) return;
                    setOutput(result);
                    setStatus(langName(fSrc) + " → " + langName(fDst));
                    saveHistory(text, result, fSrc, fDst);
                });
            } catch (Exception e) {
                handler.post(() -> {
                    if (seq != requestSeq) return;
                    lastRequestedKey = "";
                    setStatus("翻译失败：网络或接口暂时不可用，稍后再试");
                });
            }
        });
    }

    /** 长文本按段落切块，逐块翻译再拼回去。 */
    private String translateLong(String text, String src, String dst) throws Exception {
        if (text.length() <= 4000) return translateOnce(text, src, dst);
        List<String> chunks = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (String para : text.split("\n", -1)) {
            // 单段就超过上限的，硬切
            while (para.length() > 4000) {
                if (cur.length() > 0) {
                    chunks.add(cur.toString());
                    cur.setLength(0);
                }
                chunks.add(para.substring(0, 4000));
                para = para.substring(4000);
            }
            if (cur.length() + para.length() + 1 > 4000 && cur.length() > 0) {
                chunks.add(cur.toString());
                cur.setLength(0);
            }
            if (cur.length() > 0) cur.append('\n');
            cur.append(para);
        }
        if (cur.length() > 0) chunks.add(cur.toString());
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < chunks.size(); i++) {
            if (i > 0) sb.append('\n');
            sb.append(translateOnce(chunks.get(i), src, dst));
        }
        return sb.toString();
    }

    private String translateOnce(String text, String src, String dst) throws Exception {
        String urlStr = ENDPOINT
                + "?from=" + URLEncoder.encode(src, "UTF-8")
                + "&to=" + URLEncoder.encode(dst, "UTF-8")
                + "&isEnterpriseClient=false";
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(15000);
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        conn.setRequestProperty("User-Agent", UA);

        JSONArray body = new JSONArray();
        body.put(text);
        byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
        try (OutputStream os = conn.getOutputStream()) {
            os.write(payload);
        }

        int code = conn.getResponseCode();
        InputStream in = code >= 200 && code < 300
                ? conn.getInputStream() : conn.getErrorStream();
        StringBuilder sb = new StringBuilder();
        if (in != null) {
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(in, StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
            }
        }
        conn.disconnect();
        if (code < 200 || code >= 300) {
            throw new IllegalStateException("HTTP " + code);
        }
        JSONArray arr = new JSONArray(sb.toString());
        JSONObject first = arr.getJSONObject(0);
        return first.getJSONArray("translations").getJSONObject(0).getString("text");
    }

    // ---------- 剪贴板 / 朗读 ----------

    private void pasteFromClipboard() {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null && cm.hasPrimaryClip()
                && cm.getPrimaryClip().getItemCount() > 0) {
            CharSequence cs = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
            if (cs != null && cs.length() > 0) {
                input.setText(cs.toString());
                input.setSelection(input.getText().length());
                translateNow();
                return;
            }
        }
        Toast.makeText(this, "剪贴板是空的", Toast.LENGTH_SHORT).show();
    }

    private void copyOutput() {
        String out = output.getText().toString();
        if (out.isEmpty()) {
            Toast.makeText(this, "还没有译文", Toast.LENGTH_SHORT).show();
            return;
        }
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("译文", out));
            Toast.makeText(this, "已复制", Toast.LENGTH_SHORT).show();
        }
    }

    private void speakOutput() {
        String out = output.getText().toString().trim();
        if (out.isEmpty()) {
            Toast.makeText(this, "还没有译文", Toast.LENGTH_SHORT).show();
            return;
        }
        if (tts == null) {
            tts = new TextToSpeech(this, statusCode -> {
                ttsReady = statusCode == TextToSpeech.SUCCESS;
                if (ttsReady) speakOutput();
                else Toast.makeText(this, "朗读引擎不可用", Toast.LENGTH_SHORT).show();
            });
            return;
        }
        if (!ttsReady) return;
        Locale locale;
        switch (DST_CODES[dstIndex]) {
            case "ja": locale = Locale.JAPAN; break;
            case "en": locale = Locale.US; break;
            default: locale = Locale.CHINA; break;
        }
        int r = tts.setLanguage(locale);
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
            Toast.makeText(this, "手机没有这个语言的朗读引擎", Toast.LENGTH_SHORT).show();
            return;
        }
        tts.speak(out, TextToSpeech.QUEUE_FLUSH, null, "jianyi");
    }

    // ---------- 历史记录（本机，最多 50 条） ----------

    private JSONArray loadHistory() {
        String s = getSharedPreferences("jianyi", MODE_PRIVATE).getString("history", "[]");
        try {
            return new JSONArray(s);
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    private void saveHistory(String srcText, String dstText, String src, String dst) {
        try {
            JSONArray old = loadHistory();
            if (old.length() > 0) {
                JSONObject top = old.getJSONObject(0);
                // 和最新一条相同就不重复记
                if (srcText.equals(top.optString("s"))
                        && dstText.equals(top.optString("t"))) return;
            }
            JSONArray arr = new JSONArray();
            JSONObject item = new JSONObject();
            item.put("s", srcText);
            item.put("t", dstText);
            item.put("src", src);
            item.put("dst", dst);
            arr.put(item);
            for (int i = 0; i < old.length() && arr.length() < 50; i++) {
                JSONObject prev = old.getJSONObject(i);
                // 打字过程中自动翻译的半成品（新原文以旧原文开头、同方向）不留，
                // 只保留最终版，避免历史记录被刷屏
                if (i == 0
                        && src.equals(prev.optString("src"))
                        && dst.equals(prev.optString("dst"))
                        && srcText.startsWith(prev.optString("s"))
                        && !prev.optString("s").isEmpty()) {
                    continue;
                }
                arr.put(prev);
            }
            getSharedPreferences("jianyi", MODE_PRIVATE).edit()
                    .putString("history", arr.toString()).apply();
            renderHistory();
        } catch (Exception ignored) {
        }
    }

    private void renderHistory() {
        if (historyBox == null) return;
        historyBox.removeAllViews();
        JSONArray arr = loadHistory();
        if (arr.length() == 0) {
            TextView empty = new TextView(this);
            empty.setText("暂无");
            empty.setTextSize(13);
            empty.setTextColor(cMuted);
            historyBox.addView(empty);
            return;
        }
        for (int i = 0; i < arr.length(); i++) {
            JSONObject item = arr.optJSONObject(i);
            if (item == null) continue;
            final String s = item.optString("s");
            final String t = item.optString("t");
            final String src = item.optString("src");
            final String dst = item.optString("dst");

            TextView tv = new TextView(this);
            tv.setText(s + "\n→ " + t);
            tv.setTextSize(14);
            tv.setTextColor(cText);
            tv.setMaxLines(4);
            tv.setPadding(dp(14), dp(10), dp(14), dp(10));
            tv.setBackground(rounded(cSurface, cBorder));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, 0, dp(8));
            tv.setLayoutParams(lp);
            tv.setOnClickListener(v -> {
                int si = indexOf(SRC_CODES, src);
                int di = indexOf(DST_CODES, dst);
                if (si >= 0) srcIndex = si;
                if (di >= 0) dstIndex = di;
                refreshLangBar();
                // 译文已经有了，标记为已请求，避免填回输入框后又自动翻译一遍
                lastRequestedKey = src + ">" + dst + ":" + s.trim();
                input.setText(s);
                input.setSelection(input.getText().length());
                setOutput(t);
                setStatus(langName(src) + " → " + langName(dst));
            });
            historyBox.addView(tv);
        }
    }

    @Override
    protected void onDestroy() {
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
        executor.shutdownNow();
        super.onDestroy();
    }
}
