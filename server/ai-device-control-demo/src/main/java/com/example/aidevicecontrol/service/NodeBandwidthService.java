package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.SrtNode;
import com.example.aidevicecontrol.entity.StreamIpConfig;
import com.example.aidevicecontrol.repository.SrtNodeRepository;
import com.example.aidevicecontrol.repository.StreamIpConfigRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 节点带宽是否到上限（SRS / SRT 自动分配共用）：人数、带宽任一个到上限，自动分配就去下一台。
 *
 * - 上限 = 最大带宽（Mbps，0 = 没填，不按带宽判断）× 最高用到（%，默认 90）。
 * - 现在用了多少 = 这台机器网卡最近 1 分钟平均的收、发里较大的那个（{@link SrtStatsService#avgMbps}，节点每 10 秒上报）。
 *   是整机流量：同一台机器上的 SRS、SRT、远程控制中转都算在内。
 * - 没有新鲜的上报（节点离线 / 没装上报 / 后端刚重启）= 不知道，只按人数判断。
 * - 同一台机器在 SRS、SRT 两张表里都有时，带宽只填一边就行；两边都填了各用各的。
 */
@Service
public class NodeBandwidthService {

    public static final int DEFAULT_PCT = 90;

    @Autowired
    private SrtStatsService statsService;

    @Autowired
    private SrtNodeRepository srtNodeRepository;

    @Autowired
    private StreamIpConfigRepository streamIpConfigRepository;

    /** @param usedMbps 最近 1 分钟平均，-1 = 不知道；@param maxMbps 最大带宽，0 = 没填；@param pct 最高用到百分之几 */
    public record Usage(double usedMbps, int maxMbps, int pct) {

        /** 实际上限（Mbps），0 = 不限 */
        public double limitMbps() {
            return maxMbps <= 0 ? 0 : maxMbps * pct / 100.0;
        }

        public boolean over() {
            return usedMbps >= 0 && maxMbps > 0 && usedMbps >= limitMbps();
        }

        /** 占上限的比例，用来在「全都超了」时挑最空的一台 */
        public double ratio() {
            return usedMbps < 0 || maxMbps <= 0 ? 0 : usedMbps / limitMbps();
        }

        public String text() {
            return Math.round(usedMbps) + "M/" + Math.round(limitMbps()) + "M";
        }

        /** 给总后台展示 */
        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("usedMbps", usedMbps < 0 ? null : Math.round(usedMbps * 10) / 10.0);
            m.put("maxMbps", maxMbps);
            m.put("pct", pct);
            m.put("limitMbps", Math.round(limitMbps() * 10) / 10.0);
            m.put("over", over());
            return m;
        }
    }

    private static final Usage UNKNOWN = new Usage(-1, 0, DEFAULT_PCT);

    public Usage of(SrtNode n) {
        try {
            if (n.getBandwidthMbps() != null && n.getBandwidthMbps() > 0) {
                return usage(n.getHost(), n.getBandwidthMbps(), n.getBandwidthPct());
            }
            StreamIpConfig same = streamIpConfigRepository.findByIpAddress(n.getHost()).orElse(null);
            return same == null ? usage(n.getHost(), 0, n.getBandwidthPct())
                    : usage(n.getHost(), same.getBandwidthMbps(), same.getBandwidthPct());
        } catch (Exception e) {
            return failed(n.getHost(), e);
        }
    }

    public Usage of(StreamIpConfig n) {
        try {
            if (n.getBandwidthMbps() > 0) return usage(n.getIpAddress(), n.getBandwidthMbps(), n.getBandwidthPct());
            for (SrtNode s : srtNodeRepository.findAll()) {
                if (s.getHost() != null && s.getHost().trim().equals(n.getIpAddress())
                        && s.getBandwidthMbps() != null && s.getBandwidthMbps() > 0) {
                    return usage(n.getIpAddress(), s.getBandwidthMbps(), s.getBandwidthPct());
                }
            }
            return usage(n.getIpAddress(), 0, n.getBandwidthPct());
        } catch (Exception e) {
            return failed(n.getIpAddress(), e);
        }
    }

    private Usage usage(String host, int maxMbps, int pct) {
        return new Usage(statsService.avgMbps(host), maxMbps, pct);
    }

    /** 查带宽出错不能影响登录：当作不知道，只按人数分 */
    private static Usage failed(String host, Exception e) {
        System.err.println("⚠️ [节点带宽] 查 " + host + " 失败，只按人数判断: " + e.getMessage());
        return UNKNOWN;
    }

    /** 百分比：没填 / 不合法按默认 */
    public static int normPct(Integer pct) {
        return pct == null || pct < 1 || pct > 100 ? DEFAULT_PCT : pct;
    }
}
