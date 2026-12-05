package com.example.aidevicecontrol.service;

import cloud.tianai.captcha.application.CaptchaImageType;
import cloud.tianai.captcha.application.ImageCaptchaApplication;
import cloud.tianai.captcha.application.TACBuilder;
import cloud.tianai.captcha.application.vo.ImageCaptchaVO;
import cloud.tianai.captcha.cache.CacheStore;
import cloud.tianai.captcha.common.AnyMap;
import cloud.tianai.captcha.common.constant.CaptchaTypeConstant;
import cloud.tianai.captcha.common.response.ApiResponse;
import cloud.tianai.captcha.resource.common.model.dto.Resource;
import cloud.tianai.captcha.validator.common.model.dto.ImageCaptchaTrack;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * PC 登录图形验证码，三种：文字点选（按顺序点出图里打乱的汉字）、滑块（拖到缺口）—— 开源 dromara/tianai-captcha 生成和校验；
 * 数字计算（图里一道加 / 减 / 乘题，填结果）—— 自己画。
 * 验证数据存 Redis（蓝绿两个容器共用），一次性、2 分钟过期；背景图启动时随机生成 12 张杂色图。
 * 开关 system_config pc_login_captcha_mode：off（缺省）/ always（PC 主程序每次登录都要，子进程 zjc_worker 不要）/ users:账号,…（只对这些账号）。
 * 方式 system_config pc_login_captcha_type：word_click（缺省）/ slider / math / random；客户端领图时带 types=它会的几种，
 * 没带（8.8.2 / OTG 1.0.13 只会文字点选）或不会后台选的那种 → 文字点选。
 */
@Service
public class CaptchaService {

    public static final String MODE_KEY = "pc_login_captcha_mode";
    public static final String TYPE_KEY = "pc_login_captcha_type";
    public static final java.util.List<String> TYPE_OPTIONS = java.util.List.of("word_click", "slider", "math", "random");
    public static final String WORD = CaptchaTypeConstant.WORD_IMAGE_CLICK;
    public static final String SLIDER = CaptchaTypeConstant.SLIDER;
    public static final String MATH = "MATH";
    private static final int MATH_W = 240;
    private static final int MATH_H = 90;
    private static final String REDIS_PREFIX = "captcha:tac:";
    private static final int BG_COUNT = 12;
    private static final int BG_W = 600;
    private static final int BG_H = 360;
    private static final int GEN_PER_MIN_PER_IP = 30;
    private static final long PASS_TTL_MIN = 5;
    /** 从领到图到提交最少要这么久（脚本拿到图立刻提交的直接判不通过） */
    long minSolveMs = 1000;

    @Autowired
    private StringRedisTemplate redis;

    @Autowired
    private SystemConfigService systemConfigService;

    private final ObjectMapper json = new ObjectMapper();
    private ImageCaptchaApplication app;

    @PostConstruct
    public void init() throws Exception {
        Path dir = Files.createTempDirectory("yql-captcha-bg");
        TACBuilder b = TACBuilder.builder()
                .addDefaultTemplate()
                .setCacheStore(new RedisCacheStore())
                .expire(WORD, 120_000L)
                .expire(SLIDER, 120_000L);
        SecureRandom rnd = new SecureRandom();
        for (int i = 0; i < BG_COUNT; i++) {
            File f = dir.resolve("bg_" + i + ".jpg").toFile();
            ImageIO.write(randomBackground(rnd), "jpg", f);
            b.addResource(WORD, new Resource("file", f.getAbsolutePath()));
            b.addResource(SLIDER, new Resource("file", f.getAbsolutePath()));
        }
        app = b.build();
    }

    @PreDestroy
    public void close() {
        try {
            if (app != null) app.close();
        } catch (Exception ignored) {
        }
    }

    /** 开关：off / always / users:账号1,账号2（只对这几个账号要求，新版 PC 上线前实测用） */
    public boolean requiredForPcLogin(String username) {
        String mode = systemConfigService.get(MODE_KEY, "off").trim();
        if ("always".equalsIgnoreCase(mode)) {
            return true;
        }
        if (username != null && mode.toLowerCase().startsWith("users:")) {
            for (String u : mode.substring(6).split(",")) {
                if (u.trim().equalsIgnoreCase(username.trim())) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * 验证码过了、密码也对，却卡在新电脑二级密码 / 电脑数超限 / 设备已解绑 / AI全能版到期时记一张通过凭证：
     * 同一账号 + 同一台电脑 + 同一 IP（/64）5 分钟内下一次登录不再要验证码，用一次作废（原来验证码一次性，
     * 输完二级密码重登又要验证码、点完验证码重登又没带二级密码，两个弹框来回转）。
     */
    public void rememberPass(String username, String pcDeviceId, String clientIp) {
        String k = passKey(username, pcDeviceId);
        if (k == null) return;
        redis.opsForValue().set(k, LoginGuardService.ipKey(clientIp), PASS_TTL_MIN, TimeUnit.MINUTES);
    }

    /** 有这张凭证且 IP 对得上 → 消耗并返回 true */
    public boolean consumePass(String username, String pcDeviceId, String clientIp) {
        String k = passKey(username, pcDeviceId);
        if (k == null) return false;
        String ip = redis.opsForValue().getAndDelete(k);
        return ip != null && ip.equals(LoginGuardService.ipKey(clientIp));
    }

    private static String passKey(String username, String pcDeviceId) {
        if (username == null || username.isBlank() || pcDeviceId == null || pcDeviceId.isBlank()) return null;
        return REDIS_PREFIX + "pass:" + username.trim().toLowerCase() + "|" + pcDeviceId.trim();
    }

    /**
     * PC 账号的敏感操作（改 PC 登录密码、二级密码开启 / 修改 / 关闭、PC 改手机密码）：开关同 PC 登录（{@link #requiredForPcLogin}）。
     * 返回 null = 不要求或已通过；否则是错误响应体（code 1010 没带 / 1011 没通过，都带 needCaptcha），1011 由调用方记失败次数。
     */
    public Map<String, Object> checkPcOp(com.example.aidevicecontrol.entity.User u, Object captchaId, Object track, Object answer) {
        if (u == null || u.getUserType() != com.example.aidevicecontrol.enums.UserType.VIP_CONTROL
                || !requiredForPcLogin(u.getUsername())) {
            return null;
        }
        String id = captchaId == null ? null : String.valueOf(captchaId);
        String ans = answer == null ? null : String.valueOf(answer);
        Map<String, Object> err = new LinkedHashMap<>();
        err.put("needCaptcha", true);
        if (id == null || id.isBlank() || (track == null && (ans == null || ans.isBlank()))) {
            err.put("error", "请完成图形验证（旧版本请先更新到最新版本）");
            err.put("code", 1010);
            return err;
        }
        if (!verify(id, track, ans)) {
            err.put("error", "图形验证未通过，请重新验证");
            err.put("code", 1011);
            return err;
        }
        return null;
    }

    public Map<String, Object> generate(String clientIp) {
        return generate(clientIp, null);
    }

    /** 后台选的方式 ∩ 客户端会的（types 逗号分隔，如 WORD_IMAGE_CLICK,SLIDER,MATH；空 = 只会文字点选） */
    String pickType(String clientTypes) {
        java.util.Set<String> can = new java.util.LinkedHashSet<>();
        can.add(WORD);
        if (clientTypes != null) {
            for (String t : clientTypes.split(",")) {
                String s = t.trim().toUpperCase();
                if (s.equals(SLIDER) || s.equals(MATH)) can.add(s);
            }
        }
        String raw = systemConfigService.get(TYPE_KEY, "word_click");
        String cfg = raw == null ? "word_click" : raw.trim().toLowerCase();
        String want = switch (cfg) {
            case "slider" -> SLIDER;
            case "math" -> MATH;
            case "random" -> new java.util.ArrayList<>(can).get(new SecureRandom().nextInt(can.size()));
            default -> WORD;
        };
        return can.contains(want) ? want : WORD;
    }

    /** 生成一张验证码；同一 IP 每分钟最多 GEN_PER_MIN_PER_IP 张（生成要画图，防被刷占 CPU），超了返回 null */
    public Map<String, Object> generate(String clientIp, String clientTypes) {
        String k = REDIS_PREFIX + "gen:" + LoginGuardService.ipKey(clientIp);
        Long n = redis.opsForValue().increment(k);
        if (n != null && n == 1L) {
            redis.expire(k, 60, TimeUnit.SECONDS);
        }
        if (n != null && n > GEN_PER_MIN_PER_IP) {
            return null;
        }
        String type = pickType(clientTypes);
        if (MATH.equals(type)) {
            return generateMath();
        }
        ApiResponse<ImageCaptchaVO> r = app.generateCaptcha(type, CaptchaImageType.JPEG_PNG);
        ImageCaptchaVO vo = r.getData();
        redis.opsForValue().set(REDIS_PREFIX + "issued:" + vo.getId(), String.valueOf(System.currentTimeMillis()), 3, TimeUnit.MINUTES);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("captchaId", vo.getId());
        m.put("type", vo.getType());
        m.put("backgroundImage", vo.getBackgroundImage());
        m.put("templateImage", vo.getTemplateImage());
        m.put("backgroundImageWidth", vo.getBackgroundImageWidth());
        m.put("backgroundImageHeight", vo.getBackgroundImageHeight());
        m.put("templateImageWidth", vo.getTemplateImageWidth());
        m.put("templateImageHeight", vo.getTemplateImageHeight());
        m.put("expireSeconds", 120);
        return m;
    }

    public boolean verify(String captchaId, Object track) {
        return verify(captchaId, track, null);
    }

    /**
     * 校验（一次性，校验后作废）。文字点选 / 滑块用 track = 客户端轨迹：bgImageWidth / bgImageHeight（界面上显示的尺寸）、
     * trackList[{x, y, t, type}]（点选 = 按顺序的 click；滑块 = down / move / up，按首尾 x 差算拖了多远）、startTime / stopTime；
     * 数字计算用 answer（填的结果）。
     */
    public boolean verify(String captchaId, Object track, String answer) {
        if (captchaId == null || captchaId.isBlank()) {
            return false;
        }
        String id = captchaId.trim();
        if (id.startsWith(MATH + "_")) {
            String expect = redis.opsForValue().getAndDelete(REDIS_PREFIX + "math:" + id);
            String issued = redis.opsForValue().getAndDelete(REDIS_PREFIX + "issued:" + id);
            boolean tooFast = issued == null || System.currentTimeMillis() - Long.parseLong(issued) < minSolveMs;
            return expect != null && answer != null && expect.equals(answer.trim()) && !tooFast;
        }
        if (track == null) {
            return false;
        }
        try {
            ImageCaptchaTrack t = track instanceof ImageCaptchaTrack
                    ? (ImageCaptchaTrack) track : json.convertValue(track, ImageCaptchaTrack.class);
            String issued = redis.opsForValue().getAndDelete(REDIS_PREFIX + "issued:" + captchaId.trim());
            boolean tooFast = issued == null || System.currentTimeMillis() - Long.parseLong(issued) < minSolveMs;
            if (t.getBgImageWidth() == null || t.getBgImageHeight() == null || t.getTrackList() == null) {
                app.matching(captchaId.trim(), new ImageCaptchaTrack());
                return false;
            }
            // 先 matching（同时作废这张），太快的照样作废、判不通过
            boolean ok = app.matching(captchaId.trim(), t).isSuccess();
            return ok && !tooFast;
        } catch (Exception e) {
            System.err.println("[验证码] 校验异常: " + e.getMessage());
            return false;
        }
    }

    /** 数字计算：加（1~50 + 1~50）/ 减（结果不为负）/ 乘（2~9 × 2~9），画成带干扰的图，答案进 Redis */
    private Map<String, Object> generateMath() {
        SecureRandom rnd = new SecureRandom();
        int a, b, ans;
        String op;
        switch (rnd.nextInt(3)) {
            case 0 -> { a = 1 + rnd.nextInt(50); b = 1 + rnd.nextInt(50); ans = a + b; op = "+"; }
            case 1 -> { a = 10 + rnd.nextInt(90); b = 1 + rnd.nextInt(a); ans = a - b; op = "-"; }
            default -> { a = 2 + rnd.nextInt(8); b = 2 + rnd.nextInt(8); ans = a * b; op = "×"; }
        }
        String id = MATH + "_" + java.util.UUID.randomUUID().toString().replace("-", "");
        redis.opsForValue().set(REDIS_PREFIX + "math:" + id, String.valueOf(ans), 2, TimeUnit.MINUTES);
        redis.opsForValue().set(REDIS_PREFIX + "issued:" + id, String.valueOf(System.currentTimeMillis()), 3, TimeUnit.MINUTES);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("captchaId", id);
        m.put("type", MATH);
        m.put("backgroundImage", "data:image/png;base64," + java.util.Base64.getEncoder().encodeToString(
                mathImage(a + " " + op + " " + b + " = ?", rnd)));
        m.put("backgroundImageWidth", MATH_W);
        m.put("backgroundImageHeight", MATH_H);
        m.put("expireSeconds", 120);
        return m;
    }

    static byte[] mathImage(String text, SecureRandom rnd) {
        BufferedImage img = new BufferedImage(MATH_W, MATH_H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setPaint(new GradientPaint(0, 0, randomColor(rnd, 200, 250), MATH_W, MATH_H, randomColor(rnd, 200, 250)));
        g.fillRect(0, 0, MATH_W, MATH_H);
        for (int i = 0; i < 8; i++) {
            g.setColor(randomColor(rnd, 120, 220));
            g.fillOval(rnd.nextInt(MATH_W), rnd.nextInt(MATH_H), 10 + rnd.nextInt(40), 10 + rnd.nextInt(30));
        }
        String[] fonts = {Font.SANS_SERIF, Font.SERIF, Font.MONOSPACED};
        g.setStroke(new BasicStroke(1.4f));
        for (int i = 0; i < 4; i++) {
            g.setColor(randomColor(rnd, 90, 190));
            g.drawLine(rnd.nextInt(MATH_W), rnd.nextInt(MATH_H), rnd.nextInt(MATH_W), rnd.nextInt(MATH_H));
        }
        int x = 16;
        for (char c : text.toCharArray()) {
            if (c == ' ') { x += 12; continue; }
            boolean digit = Character.isDigit(c);
            Font f = new Font(fonts[rnd.nextInt(fonts.length)], Font.BOLD, digit ? 30 + rnd.nextInt(10) : 34);
            java.awt.geom.AffineTransform at = new java.awt.geom.AffineTransform();
            if (digit) {
                at.rotate(Math.toRadians(rnd.nextInt(41) - 20));
                at.shear((rnd.nextDouble() - 0.5) * 0.4, 0);
            }
            g.setFont(f.deriveFont(at));
            g.setColor(randomColor(rnd, 10, 100));
            g.drawString(String.valueOf(c), x, digit ? 52 + rnd.nextInt(16) : 58);
            x += digit ? 17 + rnd.nextInt(4) : 22;
        }
        g.setStroke(new BasicStroke(1.2f));
        for (int i = 0; i < 2; i++) {
            g.setColor(randomColor(rnd, 40, 160));
            g.drawArc(rnd.nextInt(MATH_W / 2), rnd.nextInt(MATH_H / 2), 80 + rnd.nextInt(120), 30 + rnd.nextInt(50), rnd.nextInt(360), 180);
        }
        for (int i = 0; i < MATH_W * MATH_H / 18; i++) {
            img.setRGB(rnd.nextInt(MATH_W), rnd.nextInt(MATH_H), randomColor(rnd, 0, 255).getRGB());
        }
        g.dispose();
        try {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            ImageIO.write(img, "png", out);
            return out.toByteArray();
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static BufferedImage randomBackground(SecureRandom rnd) {
        BufferedImage img = new BufferedImage(BG_W, BG_H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setPaint(new GradientPaint(0, 0, randomColor(rnd, 90, 230), BG_W, BG_H, randomColor(rnd, 90, 230)));
        g.fillRect(0, 0, BG_W, BG_H);
        for (int i = 0; i < 40; i++) {
            g.setColor(new Color(rnd.nextInt(256), rnd.nextInt(256), rnd.nextInt(256), 60 + rnd.nextInt(90)));
            int w = 20 + rnd.nextInt(160), h = 20 + rnd.nextInt(120);
            int x = rnd.nextInt(BG_W) - w / 2, y = rnd.nextInt(BG_H) - h / 2;
            switch (rnd.nextInt(3)) {
                case 0 -> g.fillOval(x, y, w, h);
                case 1 -> g.fillRect(x, y, w, h);
                default -> g.fillPolygon(new int[]{x, x + w, x + rnd.nextInt(w + 1)}, new int[]{y + h, y + h, y}, 3);
            }
        }
        g.setStroke(new BasicStroke(1.5f));
        for (int i = 0; i < 25; i++) {
            g.setColor(new Color(rnd.nextInt(256), rnd.nextInt(256), rnd.nextInt(256), 120));
            g.drawLine(rnd.nextInt(BG_W), rnd.nextInt(BG_H), rnd.nextInt(BG_W), rnd.nextInt(BG_H));
        }
        for (int i = 0; i < BG_W * BG_H / 25; i++) {
            img.setRGB(rnd.nextInt(BG_W), rnd.nextInt(BG_H), randomColor(rnd, 0, 255).getRGB());
        }
        g.dispose();
        return img;
    }

    private static Color randomColor(SecureRandom rnd, int lo, int hi) {
        return new Color(lo + rnd.nextInt(hi - lo + 1), lo + rnd.nextInt(hi - lo + 1), lo + rnd.nextInt(hi - lo + 1));
    }

    /** tianai 的验证数据放 Redis：JSON 序列化，getAndRemove 用 GETDEL 保证一次性 */
    private class RedisCacheStore implements CacheStore {

        private AnyMap parse(String v) {
            if (v == null) return null;
            try {
                @SuppressWarnings("unchecked")
                Map<String, Object> m = json.readValue(v, LinkedHashMap.class);
                return new AnyMap(m);
            } catch (Exception e) {
                return null;
            }
        }

        @Override
        public AnyMap getCache(String key) {
            return parse(redis.opsForValue().get(REDIS_PREFIX + key));
        }

        @Override
        public AnyMap getAndRemoveCache(String key) {
            return parse(redis.opsForValue().getAndDelete(REDIS_PREFIX + key));
        }

        @Override
        public boolean setCache(String key, AnyMap data, Long expire, TimeUnit timeUnit) {
            try {
                redis.opsForValue().set(REDIS_PREFIX + key, json.writeValueAsString(data),
                        expire == null ? 120_000L : expire, timeUnit == null ? TimeUnit.MILLISECONDS : timeUnit);
                return true;
            } catch (Exception e) {
                return false;
            }
        }

        @Override
        public Long incr(String key, long delta, Long expire, TimeUnit timeUnit) {
            Long v = redis.opsForValue().increment(REDIS_PREFIX + key, delta);
            if (expire != null && timeUnit != null) {
                redis.expire(REDIS_PREFIX + key, expire, timeUnit);
            }
            return v;
        }

        @Override
        public Long getLong(String key) {
            String v = redis.opsForValue().get(REDIS_PREFIX + key);
            try {
                return v == null ? null : Long.parseLong(v);
            } catch (NumberFormatException e) {
                return null;
            }
        }

        @Override
        public void close() {
        }
    }
}
