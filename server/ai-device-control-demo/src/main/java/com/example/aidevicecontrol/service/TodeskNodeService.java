package com.example.aidevicecontrol.service;

import com.example.aidevicecontrol.entity.SrtNode;
import com.example.aidevicecontrol.entity.StreamIpConfig;
import com.example.aidevicecontrol.repository.SrtNodeRepository;
import com.example.aidevicecontrol.repository.StreamIpConfigRepository;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * ToDesk 分组的节点（PC 远程控制用的打洞 / 中转节点）。
 *
 * <p>节点还是在总后台「SRS节点管理」「SRT管理 → 节点管理」两处维护，各自多一个「ToDesk」勾选
 * （stream_ip_config.todesk / srt_node.todesk），和会员分组、OTG 分组分开、互不影响：勾不勾 ToDesk 都不改变
 * 推流节点怎么分配。这里只负责把两个池子里「启用 + 勾了 ToDesk」的节点地址合成一份。</p>
 */
@Service
public class TodeskNodeService {

    private final StreamIpConfigRepository srsRepo;
    private final SrtNodeRepository srtRepo;

    public TodeskNodeService(StreamIpConfigRepository srsRepo, SrtNodeRepository srtRepo) {
        this.srsRepo = srsRepo;
        this.srtRepo = srtRepo;
    }

    /**
     * 启用且勾了 ToDesk 的节点地址：SRS 池在前、SRT 池在后，各自按优先级；
     * 同一台机器两边都登记了只算一次（地址不分大小写）。一台都没勾就是空列表。
     */
    public List<String> hosts() {
        Set<String> seen = new LinkedHashSet<>();
        List<String> out = new ArrayList<>();
        for (StreamIpConfig n : srsRepo.findByEnabledTrueOrderByPriorityAsc()) {
            if (n.isTodesk()) add(out, seen, n.getIpAddress());
        }
        for (SrtNode n : srtRepo.findByEnabledTrueOrderByPriorityAscIdAsc()) {
            if (n.isTodesk()) add(out, seen, n.getHost());
        }
        return out;
    }

    private static void add(List<String> out, Set<String> seen, String host) {
        String h = host == null ? "" : host.trim();
        if (!h.isEmpty() && seen.add(h.toLowerCase())) out.add(h);
    }
}
