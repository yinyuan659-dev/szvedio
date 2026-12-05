package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.SystemConfig;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 档位调整一次性迁移（10-22）：「超高清」p4k 1920×1440 → 1920×1080，新增第 5 级档位 p1440（1920×1440，「超超高帧」）。
 * 库里已存的配置会覆盖 App 内置默认，所以要一起改：
 *   - video.ladder.config（SRS 档位）：android / ios 各加 p1440 = 原 p4k；android p4k 高 1440 → 1080；
 *   - srt.direct.params 及 srt.direct.params.user.*（SRT直推档位）：加 presets.p1440 = 原 p4k；p4k 高 1440 → 1080。
 * 做完写 system_config {@code tier.p1440.migrated}，之后不再执行。
 */
@Service
public class TierP1440Migration {

    private static final Logger logger = LoggerFactory.getLogger(TierP1440Migration.class);
    private static final String DONE_KEY = "tier.p1440.migrated";

    @Autowired private SystemConfigService systemConfigService;

    private final ObjectMapper om = new ObjectMapper();

    @EventListener(ApplicationReadyEvent.class)
    public void migrateOnce() {
        try {
            if (systemConfigService.get(DONE_KEY, null) != null) return;
            List<String> done = new ArrayList<>();

            String ladder = systemConfigService.get(SystemConfigService.VIDEO_LADDER_CONFIG, null);
            if (ladder != null && !ladder.isBlank()) {
                ObjectNode root = (ObjectNode) om.readTree(ladder);
                boolean changed = false;
                for (String platform : new String[] { "android", "ios" }) {
                    if (!(root.get(platform) instanceof ObjectNode)) continue;
                    ObjectNode p = (ObjectNode) root.get(platform);
                    if (!(p.get("p4k") instanceof ObjectNode)) continue;
                    ObjectNode p4k = (ObjectNode) p.get("p4k");
                    if (!p.has("p1440")) {
                        p.set("p1440", p4k.deepCopy());
                        changed = true;
                    }
                    if (p4k.path("h").asInt(0) == 1440) {
                        p4k.put("h", 1080);
                        changed = true;
                    }
                }
                if (changed) {
                    systemConfigService.set(SystemConfigService.VIDEO_LADDER_CONFIG, om.writeValueAsString(root));
                    done.add("video.ladder.config");
                }
            }

            List<String> srtKeys = new ArrayList<>();
            srtKeys.add(SrtDirectService.KEY_PARAMS);
            for (SystemConfig c : systemConfigService.getByPrefix(SrtDirectService.KEY_USER_PREFIX)) {
                srtKeys.add(c.getConfigKey());
            }
            for (String key : srtKeys) {
                String v = systemConfigService.get(key, null);
                if (v == null || v.isBlank()) continue;
                ObjectNode root = (ObjectNode) om.readTree(v);
                if (!(root.get("presets") instanceof ObjectNode)) continue;
                ObjectNode presets = (ObjectNode) root.get("presets");
                if (!(presets.get("p4k") instanceof ObjectNode)) continue;
                ObjectNode p4k = (ObjectNode) presets.get("p4k");
                boolean changed = false;
                if (!presets.has("p1440") && p4k.path("height").asInt(0) != 1080) {
                    ObjectNode p1440 = p4k.deepCopy();
                    if (p1440.has("height")) p1440.put("height", 1440);
                    presets.set("p1440", p1440);
                    changed = true;
                }
                if (p4k.path("height").asInt(0) == 1440) {
                    p4k.put("height", 1080);
                    changed = true;
                }
                if (changed) {
                    systemConfigService.set(key, om.writeValueAsString(root));
                    done.add(key);
                }
            }

            systemConfigService.set(DONE_KEY, String.join(",", done),
                    "p4k 改 1920×1080 + 新增 p1440 档的配置迁移已做（删了重启会再检查一次）");
            logger.info("[档位迁移 p1440] 完成: {}", done.isEmpty() ? "无需修改" : done);
        } catch (Exception e) {
            logger.error("[档位迁移 p1440] 失败（下次启动重试）: {}", e.getMessage());
        }
    }
}
