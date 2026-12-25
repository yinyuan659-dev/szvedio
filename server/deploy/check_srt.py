# -*- coding: utf-8 -*-
# 查一个账号的 SRT 码率上不去是节点问题还是手机 / 线路问题。只读：只看日志和 SELECT，不改任何东西。
# 用法（在主服务器上跑）： python3 - 账号 [天数，默认 3]
import datetime, os, re, statistics, subprocess, sys

ACC = sys.argv[1] if len(sys.argv) > 1 else 'chen012536'
DAYS = int(sys.argv[2]) if len(sys.argv) > 2 else 3
ROOT = os.environ.get('YQL_UPLOADS', '/opt/yql/uploads')
TAIL_OTHERS = 3 * 1024 * 1024          # 别的账号只看每个日志最后 3MB
if not re.match(r'^[A-Za-z0-9_.\-]{2,50}$', ACC):
    sys.exit('账号只能是字母数字')
try:
    sys.stdout = open(1, 'w', encoding='utf-8', errors='replace', closefd=False)
except Exception:
    pass

def p(*a):
    print(*a); sys.stdout.flush()

def mask(s):
    return re.sub(r'VID_[0-9A-Za-z]+_\d+', 'VID_***', s)

def med(v):
    return statistics.median(v) if v else 0

# ---------- 数据库（查不到也不影响后面） ----------
def sql(q):
    try:
        names = subprocess.run(['docker', 'ps', '--format', '{{.Names}}'], stdout=subprocess.PIPE, timeout=20).stdout.decode().split()
        c = [n for n in names if 'mysql' in n.lower()][0]
        def run(text):
            r = subprocess.run(['docker', 'exec', '-i', c, 'sh', '-c', 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot -N --default-character-set=utf8mb4'],
                               input=text.encode(), stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=40)
            if r.returncode:
                raise RuntimeError(r.stderr.decode(errors='replace').strip()[:200])
            return [l.split('\t') for l in r.stdout.decode(errors='replace').splitlines()]
        db = run("SELECT table_schema FROM information_schema.tables WHERE table_name='srt_node' LIMIT 1;")[0][0]
        return run('USE `%s`; %s' % (db, q))
    except Exception as e:
        p('  （数据库没查到：%s）' % e)
        return []

p('======== 1. 账号 ========')
names = {ACC.lower()}
for r in sql("SELECT id, username, nickname, user_type, activation_level, activation_expire_at FROM users WHERE username='%s' OR nickname='%s' LIMIT 5;" % (ACC, ACC)):
    p('  id=%s 账号=%s 昵称=%s 类型=%s 等级=%s 到期=%s' % tuple(r[:6]))
    names.add(re.sub(r'[^a-zA-Z0-9_\-.]', '', r[1]).lower())
p('  SRT 节点表（名称 / 地址 / 启用 / 最大路数 / 带宽Mbps）：')
node_name = {}
for r in sql("SELECT host, name, enabled+0, max_streams, bandwidth_mbps FROM srt_node ORDER BY id;"):
    node_name[r[0]] = r[1]
    p('    %-18s %-16s 启用=%s 最大%s路 带宽%s' % (r[1], r[0], r[2], r[3], r[4]))

# ---------- 解析手机端 SRT 日志 ----------
T = re.compile(r'(\d\d:\d\d):\d\d')
START = re.compile(r'开始推流 srt://([^:\s]+):\d+.*?档位=(\S+)')
ENC = re.compile(r'编码 (\d+x\d+) (\d+)kbps/目标(\d+)\S* (\d+)fps')
SRT = re.compile(r'SRT 发送([\d.]+)Mbps 估计([\d.]+)Mbps RTT(\d+)ms 发送缓冲(-?\d+)ms 在途\d+ 本秒丢(-?\d+) 重传(-?\d+) 迟到丢(-?\d+) 断线丢帧\d+ 重连(\d+)')
PCT = re.compile(r'码率(\d+)%\)')

def parse(path, tail=None):
    host, out, starts, events = None, [], [], []
    with open(path, 'rb') as f:
        size = os.fstat(f.fileno()).st_size
        if tail and size > tail:
            for l in f.read(65536).decode('utf-8', 'replace').splitlines():
                m = START.search(l)
                if m: host = m.group(1)
            f.seek(size - tail); f.readline()
        for raw in f:
            l = raw.decode('utf-8', 'replace').rstrip()
            t = T.search(l); t = t.group(1) if t else ''
            m = START.search(l)
            if m:
                host = m.group(1); starts.append(l); continue
            e, s = ENC.search(l), SRT.search(l)
            if e and s:
                pct = PCT.search(l); pct = int(pct.group(1)) if pct else 100
                tgt = int(e.group(3))
                if not tgt or not int(e.group(2)): continue
                out.append(dict(t=t, host=host or '?', size=e.group(1), enc=int(e.group(2)), tgt=tgt, base=tgt * 100 // max(pct, 1), pct=pct,
                                fps=int(e.group(4)), send=float(s.group(1)), est=float(s.group(2)), rtt=int(s.group(3)), buf=int(s.group(4)),
                                loss=max(0, int(s.group(5))), drop=max(0, int(s.group(7))), reconn=int(s.group(8)), line=l))
            elif re.search(r'峰值控制 (压峰值|回落)|码率失控|断开|重连|发送阻塞|档位.*→|切档', l):
                events.append(l)
    return out, starts, events

today = datetime.datetime.utcnow() + datetime.timedelta(hours=8)
dates = [(today - datetime.timedelta(days=i)).strftime('%Y-%m-%d') for i in range(DAYS)]
mine, others, vids = [], [], set()
for d in dates:
    base = os.path.join(ROOT, 'srtlog', d)
    if not os.path.isdir(base): continue
    for s in os.listdir(base):
        try:
            acc = open(os.path.join(base, s, 'account.txt'), encoding='utf-8', errors='replace').read().strip()
        except Exception:
            continue
        for fn in ('Android-srt.log', 'iOS-srt.log'):
            path = os.path.join(base, s, fn)
            if os.path.isfile(path):
                (mine if acc.lower() in names else others).append((os.path.getmtime(path), d, acc, fn[:-8], path))
                if acc.lower() in names: vids.add(s.rsplit('_', 1)[0])

p('\n======== 2. 这个账号近 %d 天的 SRT 推流 ========' % DAYS)
hosts, all_rows = set(), []
if not mine:
    sw = sql("SELECT config_value FROM system_config WHERE config_key='srt.log.enabled';")
    p('  没有 SRT 日志。SRT 日志开关 = %s（总后台 SRT管理 → SRT日志，打开后让客户重推几分钟再查）' % (sw[0][0] if sw else '?'))
for _, d, acc, fn, path in sorted(mine)[-12:]:
    rows, starts, events = parse(path)
    p('\n--- %s %s（%s，%d 秒有效统计）' % (d, fn, acc, len(rows)))
    for l in starts[-3:]: p('  ' + mask(l)[:420])
    seg = []
    for r in rows:                                  # 节点 / 分辨率 / 档位目标一变就另起一段
        k = (r['host'], r['size'], r['base'] // 200)
        if not seg or seg[-1][0] != k: seg.append((k, []))
        seg[-1][1].append(r)
    seg = [x for x in seg if len(x[1]) >= 10]
    for k, v in seg[-15:]:
        p('  %s~%s %-15s %-9s 设定%5d 目标%5d 实际%5d kbps | 被压到≤50%%的时间%3d%% | RTT%4d 缓冲%4dms 估计带宽%6.1fM 每秒丢%5.1f 迟到丢%5.1f %2dfps' % (
            v[0]['t'], v[-1]['t'], node_name.get(k[0], k[0]), k[1], med([r['base'] for r in v]), med([r['tgt'] for r in v]), med([r['enc'] for r in v]),
            100 * sum(r['pct'] <= 50 for r in v) // len(v), med([r['rtt'] for r in v]), med([r['buf'] for r in v]), med([r['est'] for r in v]),
            sum(r['loss'] for r in v) / len(v), sum(r['drop'] for r in v) / len(v), med([r['fps'] for r in v])))
    for l in events[-6:]: p('    · ' + mask(l)[:230])
    if rows: p('    最后一条：' + mask(rows[-1]['line'])[:420])
    all_rows += rows
    hosts |= {r['host'] for r in rows if r['host'] != '?'}

p('\n======== 3. 同节点的其它账号（节点有没有问题看这里） ========')
summary = {}
for _, d, acc, fn, path in sorted(others, reverse=True)[:400]:
    try:
        rows, _, _ = parse(path, TAIL_OTHERS)
    except Exception:
        continue
    for r in rows:
        summary.setdefault(r['host'], {}).setdefault(acc, []).append(r)

def stat(v):
    return (med([r['enc'] * 100.0 / max(r['base'], 1) for r in v]), 100.0 * sum(r['pct'] <= 50 for r in v) / len(v), med([r['rtt'] for r in v]),
            sum(r['loss'] for r in v) / len(v), med([r['enc'] for r in v]))
for h in sorted(summary, key=lambda x: (x not in hosts, x)):
    acs = {a: v for a, v in summary[h].items() if len(v) >= 60}
    if not acs: continue
    st = {a: stat(v) for a, v in acs.items()}
    p('%s %s（%s）：%d 个账号，码率正常的（实际≥设定70%%）%d 个，RTT 中位 %dms' % ('★' if h in hosts else ' ', node_name.get(h, '?'), h, len(st),
      sum(x[0] >= 70 for x in st.values()), med([x[2] for x in st.values()])))
    if h in hosts:
        for a, x in sorted(st.items(), key=lambda i: i[1][0])[:25]:
            p('    %-18s 实际%5d kbps = 设定的%4d%% | 被压%3d%% | RTT%4d | 每秒丢%5.1f' % (a[:18], x[4], x[0], x[1], x[2], x[3]))

p('\n======== 4. SRS 那边（同一台手机的省流 / SRS 日志） ========')
found = 0
for d in dates:
    base = os.path.join(ROOT, 'p2plog', d)
    if not vids or not os.path.isdir(base): continue
    for s in sorted(os.listdir(base)):
        if s.rsplit('_', 1)[0] not in vids: continue
        for fn in ('ios-p2p.log', 'Android-p2p.log'):
            f = os.path.join(base, s, fn)
            if not os.path.isfile(f): continue
            ls = [l for l in open(f, encoding='utf-8', errors='replace') if re.search(r'\d+\s*k(bps)?\b', l) and re.search(r'码率|kbps', l)]
            found += 1
            if found <= 5:
                p('  %s %s 共 %d 行带码率，最后 3 行：' % (d, fn, len(ls)))
                for l in ls[-3:]: p('    ' + mask(l.strip())[:300])
if not found: p('  没有（不影响判断）')

p('\n======== 5. 主服务器到节点 ========')
for h in sorted(hosts):
    try:
        r = subprocess.run(['ping', '-c', '10', '-i', '0.3', '-W', '2', h], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=30)
        p('  %s(%s)：%s' % (node_name.get(h, '?'), h, ' | '.join(r.stdout.decode(errors='replace').strip().splitlines()[-2:])))
    except Exception as e:
        p('  %s(%s)：没测成（%s）' % (node_name.get(h, '?'), h, e))

p('\n======== 6. 初步判断（以第 2、3 段的数为准） ========')
for h in sorted(hosts):
    v = [r for r in all_rows if r['host'] == h]
    if len(v) < 30: continue
    ratio, squeezed, rtt, loss, enc = stat(v)
    oth = [stat(x)[0] for x in summary.get(h, {}).values() if len(x) >= 60]
    n = node_name.get(h, h)
    if ratio >= 70:
        p('  %s：实际 %d kbps 已经是设定的 %d%%，码率低是档位 / 清晰度设得低，不是节点。' % (n, enc, ratio))
    elif len(oth) >= 3 and sum(x < 70 for x in oth) * 2 > len(oth):
        p('  %s：同节点 %d 个账号里 %d 个也上不去 → 偏向节点或节点线路问题。' % (n, len(oth), sum(x < 70 for x in oth)))
    elif len(oth) >= 3:
        p('  %s：同节点 %d 个账号里 %d 个正常，只有这个账号低（设定的 %d%%）→ 不像节点问题。' % (n, len(oth), sum(x >= 70 for x in oth), ratio))
    else:
        p('  %s：这个账号只有设定的 %d%%，但同节点可对比的账号只有 %d 个，光凭这个定不了是不是节点。' % (n, ratio, len(oth)))
    if ratio < 70 and squeezed >= 30:
        p('     %d%% 的时间手机把目标码率压到一半以下（RTT %dms，每秒丢 %.1f 包）→ %s' % (squeezed, rtt, loss,
          '有丢包，手机到节点这段线路不稳' if loss >= 5 else '基本没丢包，是延迟高触发了手机的峰值控制，不是带宽不够'))
p('\n查完了，把上面全部内容发给我。')
