echo "== test5 相关日志(10min) =="
journalctl -u mediamtx --no-pager --since '-10 min' | grep -E '\[SRT\]|path test5|is reading' | grep -v 'no stream' | cut -c60-210 | tail -n 10
for i in 1 2; do
echo "== 采样 $i =="
curl -s -m 5 http://127.0.0.1:9997/v3/srtconns/list | python3 -c '
import sys, json
d = json.load(sys.stdin)
for c in d.get("items", []):
    rcv = c["packetsReceived"]; loss = c["packetsReceivedLoss"]
    print(c["remoteAddr"], c["path"], "收包=%d 丢包=%d(%.2f%%) 重传收回=%d 丢弃=%d RTT=%.0fms 收速=%.2fMbps 已收=%.1fMB" % (
          rcv, loss, 100.0*loss/max(rcv+loss,1), c["packetsReceivedRetrans"], c["packetsReceivedDrop"],
          c["msRTT"], c["mbpsReceiveRate"], c["bytesReceived"]/1e6))
if not d.get("items"): print("当前没有推流连接")
'
curl -s -m 5 http://127.0.0.1:9997/v3/webrtcsessions/list | python3 -c '
import sys, json
d = json.load(sys.stdin)
for s in d.get("items", []):
    print("观看", s["remoteAddr"], s["path"], s["state"], "已发=%.1fMB" % (s["bytesSent"]/1e6), "rtp丢=%s" % s.get("rtpPacketsLost"), "jitter=%s" % s.get("rtpPacketsJitter"))
'
[ $i = 1 ] && sleep 5
done
