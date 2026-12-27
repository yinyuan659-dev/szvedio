# -*- coding: utf-8 -*-
# 查一个账号掉线的原因：手机网络 / 节点 / 切档 / 相机 / 后端重启。只读：只看日志和 SELECT，不改任何东西。
# 用法（主服务器上跑）： python3 - 账号 [日期，默认昨天，如 2026-12-26]      手机日志只保留 3 天，要尽早查
import collections, datetime, os, re, subprocess, sys

ACC = sys.argv[1] if len(sys.argv) > 1 else ''
import warnings; warnings.filterwarnings("ignore")
NOW = datetime.datetime.utcnow() + datetime.timedelta(hours=8)
DAY = sys.argv[2] if len(sys.argv) > 2 else (NOW - datetime.timedelta(days=1)).strftime('%Y-%m-%d')
ROOT = os.environ.get('YQL_UPLOADS', '/opt/yql/uploads')
if not re.match(r'^[A-Za-z0-9_.\-]{2,50}$', ACC) or not re.match(r'^\d{4}-\d\d-\d\d$', DAY):
    sys.exit('用法： python3 - 账号 [日期 2026-12-26]')
sys.stdout = open(1, 'w', encoding='utf-8', errors='replace', closefd=False)

def p(*a):
    print(*a); sys.stdout.flush()

def out(cmd, timeout=60, stdin=None):
    try:
        r = subprocess.run(cmd, input=stdin, stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=timeout)
        return r.returncode, r.stdout.decode('utf-8', 'replace'), r.stderr.decode('utf-8', 'replace')
    except Exception as e:
        return 1, '', str(e)[:150]

def sql(q):
    rc, o, e = out(['docker', 'exec', '-i', 'ai-device-mysql', 'sh', '-c',
                    'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot -N --default-character-set=utf8mb4 ai_device_control'], 40, q.encode())
    if rc: p('  （数据库没查到：%s）' % e.strip()[:150])
    return [l.split('\t') for l in o.splitlines()]

def mask(s):
    s = re.sub(r'VID_[0-9A-Za-z]+(_\d+)?', 'VID_***', s)
    return re.sub(r'(token|key|password)=[^&,\s}]+', r'\1=***', s)

def sec(t):
    return int(t[:2]) * 3600 + int(t[3:5]) * 60 + int(t[6:8])

p('======== 1. 账号（查 %s） ========' % DAY)
COL = 'u.id, u.username, u.nickname, u.user_type, u.activation_level, u.activation_expire_at, u.device_id, u.permanent_token, u.assigned_stream_ip_id'
rows = sql("SELECT %s FROM users u WHERE u.username='%s' OR u.nickname='%s' LIMIT 5;" % (COL, ACC, ACC))
for r in list(rows):
    if r[3] == 'VIP_CONTROL':
        p('  这是 PC 账号，下面连同它绑定的手机一起查')
        rows += sql("SELECT %s FROM device_binding b JOIN users u ON u.id=b.device_user_id WHERE b.control_user_id=%s AND b.status='ACTIVE' LIMIT 10;" % (COL, r[0]))
names, toks, devs, logins = {ACC.lower()}, set(), set(), {ACC.lower()}
for r in rows:
    p('  id=%s 账号=%s 昵称=%s 类型=%s 等级=%s 到期=%s 当前SRS节点id=%s' % (r[0], r[1], r[2], r[3], r[4], r[5], r[8]))
    logins.add(r[1].lower())
    if r[3] == 'VIP_CONTROL': continue
    names.add(re.sub(r'[^a-zA-Z0-9_\-.]', '', r[1]).lower())
    if len(r[7]) > 12: toks.add(r[7])
    if len(r[6]) > 12: devs.add(r[6])
if not rows: p('  库里没有这个账号 / 昵称，下面只按日志里的账号名找')
node = {}
for kind, q in (('SRT', 'SELECT host, name, enabled+0, id FROM srt_node'), ('SRS', "SELECT ip_address, IFNULL(remark,''), enabled+0, id FROM stream_ip_config")):
    for r in sql(q + ' ORDER BY id;'):
        node.setdefault(r[0], r[1] or r[0])
        p('    %s节点 id=%s %s %s 启用=%s' % (kind, r[3], r[0], r[1], r[2]))

# ---------- 手机 / PC 上传的日志 ----------
TS = re.compile(r'\[(\d\d:\d\d:\d\d)')
START = re.compile(r'开始推流 srt://([^:\s]+):\d+.*?档位=(\S+)')
CUT = re.compile(r'断线 (.*?)；本次连接存活 ([\d.]+)s；断前 (.*)')
WANT = ('server-recv|断线 |连接失败 |开始推流 srt|推流开始|推流结束|没有帧送来|指令通道|切网|睡眠指令|相机被系统断开|采集看门狗|无采集帧|'
        'ICE 状态|ICE状态|断线重建|SRS自动重推|SRS下发IP|\\[重连\\]|回退 SRT|强制断流')

def scan(path):
    e = dict(os.environ, LC_ALL='C')
    try:
        r = subprocess.run(['grep', '-aE', WANT, path], stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, env=e, timeout=60)
        return r.stdout.decode('utf-8', 'replace').splitlines()
    except Exception:
        return []

def phone(lines):
    ev, act, host, info, last = [], set(), '?', '', ''
    for l in lines:
        m = re.search(r'server-recv \S+ (\d\d:\d\d:\d\d)', l)
        if m: act.add((sec(m.group(1)) // 60, host)); continue
        m = TS.search(l)
        t = m.group(1) if m else last
        if not t: continue
        last = t
        m = START.search(l)
        if m: host = m.group(1); ev.append((t, 'start', host, '开始推流 档位=' + m.group(2))); continue
        m = re.search(r'SRS下发IP=([\d.]+)', l)
        if m: host = m.group(1); continue
        m = CUT.search(l)
        if m:
            k = 'self' if '主动重连' in m.group(1) else 'net'
            ev.append((t, k, host, '%s；存活%ss；断前 %s' % (m.group(1)[:90], m.group(2), m.group(3)[:130]))); continue
        if '推流开始' in l: info = l[l.find('推流开始'):][:200]
        elif '推流结束' in l: ev.append((t, 'end', host, '推流结束'))
        elif re.search(r'ICE ?状态.*(disconnected|failed|DISCONNECTED|FAILED)', l): ev.append((t, 'net', host, 'SRS ' + l[l.find('ICE'):][:60]))
        elif '没有帧送来' in l or '相机被系统断开' in l or '看门狗] 推流中' in l: ev.append((t, 'cam', host, l[14:140]))
        elif '连接失败 ' in l and '原因' in l: ev.append((t, 'fail', host, l[l.find('连接失败'):][:200]))
        elif '指令通道(WS)断开' in l: ev.append((t, 'ws', host, l[l.find('指令通道'):][:120]))
        elif '切网' in l or '睡眠指令' in l or '断线重建失败' in l or 'SRS自动重推' in l: ev.append((t, 'info', host, l[14:140]))
    return ev, act, info

def dirs(kind):
    b = os.path.join(ROOT, kind, DAY)
    return [(s, os.path.join(b, s)) for s in sorted(os.listdir(b))] if os.path.isdir(b) else []

mine, others, pcs, acct = [], [], [], {}
for s, d in dirs('srtlog'):
    try: a = open(os.path.join(d, 'account.txt'), encoding='utf-8', errors='replace').read().strip()
    except Exception: a = ''
    tok = s.rsplit('_', 1)[0]
    if a: acct[tok] = a
    me = a.lower() in names or tok in toks
    if me: toks.add(tok)
    for f in ('Android-srt.log', 'iOS-srt.log'):
        if os.path.isfile(os.path.join(d, f)): (mine if me else others).append((s, a or tok[-6:], f, os.path.join(d, f)))
    if me and os.path.isfile(os.path.join(d, 'pc-srt.log')): pcs.append(os.path.join(d, 'pc-srt.log'))
for s, d in dirs('p2plog'):
    tok = s.rsplit('_', 1)[0]
    me = tok in toks
    for f in ('Android-p2p.log', 'ios-p2p.log', 'Android-p2p-h265.log', 'ios-p2p-h265.log'):
        if os.path.isfile(os.path.join(d, f)): (mine if me else others).append((s, acct.get(tok, tok[-6:]), f, os.path.join(d, f)))

p('\n======== 2. 这个账号当天的推流和掉线 ========')
p('  当天日志：这个账号 %d 份，其它账号 %d 份' % (len(mine), len(others)))
if not mine:
    p('  没有找到这个账号的手机日志。日志开关：')
    for r in sql("SELECT config_key, config_value FROM system_config WHERE config_key IN ('srt.log.enabled','p2p.log.enabled','log.retention.days');"): p('    ' + ' = '.join(r))
LABEL = dict(start='开播', end='停播', net='★网络断', self='切档重连', cam='相机没画面', ws='指令通道断', fail='连不上节点', info='其它')
allev, cnt = [], collections.Counter()
for s, a, f, path in sorted(mine, key=lambda x: x[0].rsplit('_', 1)[-1]):
    ev, act, info = phone(scan(path))
    c = collections.Counter(e[1] for e in ev)
    ms = sorted(x[0] for x in act)
    p('\n--- %s %s 约%d分钟 %s | %s' % (a, f, len(set(ms)), ('%02d:%02d~%02d:%02d' % (ms[0] // 60, ms[0] % 60, ms[-1] // 60, ms[-1] % 60)) if ms else '', ' '.join('%s%d' % (LABEL[k], v) for k, v in c.items())))
    if info: p('    ' + mask(info))
    allev += [e + (f,) for e in ev]
    cnt.update(c)
allev.sort()
p('\n  时间线（最多 90 条）：')
for e in allev[:90]: p('    %s %s [%s] %s' % (e[0], LABEL[e[1]], node.get(e[2], e[2]), mask(e[3])))
if len(allev) > 90: p('    …… 还有 %d 条' % (len(allev) - 90))
p('  合计：' + ('，'.join('%s %d 次' % (LABEL[k], v) for k, v in cnt.most_common()) or '无'))

p('\n======== 2b. 每段日志怎么结束的（没有「推流结束」= App 突然没了 / 断网没传上来） ========')
for s_, a, f, path in sorted(mine, key=lambda x: x[0].rsplit('_', 1)[-1])[-45:]:
    try: ls = [l.rstrip() for l in open(path, encoding='utf-8', errors='replace') if l.startswith('[')]
    except Exception: continue
    if not ls: continue
    st = [l for l in ls if '统计' in l or 'RTT' in l]
    bg = [l for l in ls if re.search('进入后台|回到前台|前台服务', l)]
    p('  %s ~ %s %s 结束=%s' % (ls[0][1:9], ls[-1][1:9], f, '正常' if any('推流结束' in l for l in ls[-15:]) else '★突然中断'))
    if st: p('      最后统计 ' + mask(st[-1])[:210])
    if bg: p('      前后台   ' + mask(bg[-1])[:170])

p('\n======== 3. PC 端看到的断画面 ========')
why = collections.Counter()
for path in pcs:
    for l in scan(path):
        if '[重连]' in l or '回退 SRT' in l:
            why[re.sub(r'\d+', 'N', mask(l[l.find(']') + 1:].strip()))[:70]] += 1
for k, v in why.most_common(10): p('  %4d 次 %s' % (v, k))
if not why: p('  没有 PC 重连记录（或 PC 没上传）')

p('\n======== 4. 同一时刻同节点的其他人（判断是不是节点问题看这里） ========')
byhost, act_all = collections.defaultdict(list), collections.defaultdict(set)
mins = collections.defaultdict(collections.Counter)
for s, a, f, path in others:
    try: ev, act, _ = phone(scan(path))
    except Exception: continue
    for m, h in act: act_all[h].add((m, a)); mins[h][a] += 1
    for e in ev:
        if e[1] == 'net': byhost[e[2]].append((sec(e[0]), a))
cuts, last = [], -99
for e in allev:
    if e[1] == 'net':
        if sec(e[0]) - last >= 10: cuts.append((sec(e[0]), e[0], e[2]))
        last = sec(e[0])
myhosts = {c[2] for c in cuts} | {e[2] for e in allev if e[1] == 'start'}
for h in sorted(mins, key=lambda x: (x not in myhosts, x)):
    hrs = sum(mins[h].values()) / 60.0
    who = collections.Counter(a for _, a in byhost[h])
    p('%s %s(%s)：其他 %d 个账号共推 %.1f 小时，断 %d 次（每小时 %.2f 次）；断得多的：%s' % ('★' if h in myhosts else ' ', node.get(h, '?'), h, len(mins[h]), hrs,
      len(byhost[h]), len(byhost[h]) / hrs if hrs else 0, ' '.join('%s=%d' % x for x in who.most_common(6))))
together = alone = nobody = 0
p('  他每次网络断的前后 15 秒：')
for t, ts, h in cuts:
    on = {a for m, a in act_all[h] if abs(m - t // 60) <= 1}
    off = {a for x, a in byhost[h] if abs(x - t) <= 15}
    if off: together += 1
    elif on: alone += 1
    else: nobody += 1
    if len(cuts) <= 60: p('    %s [%s] 同节点在推 %d 人，一起断 %d 人 %s' % (ts, node.get(h, h), len(on), len(off), ' '.join(sorted(off)[:6])))
p('  小计：%d 次里，别人也一起断 %d 次；别人在推但只有他断 %d 次；当时没别人可比 %d 次' % (len(cuts), together, alone, nobody))

p('\n======== 5. 登录记录（反复登录 = App 被关 / 重进） ========')
ld = os.path.join(ROOT, 'loginlog')
seen = []
for f in sorted(os.listdir(ld)) if os.path.isdir(ld) else []:
    if not f.endswith('.txt'): continue
    for b in open(os.path.join(ld, f), encoding='utf-8', errors='replace').read().split('==================== 20'):
        if not b.startswith(DAY[2:]): continue
        # 手机登录请求里的账号是加密的，只能在这一段的响应 / 绑定账号里找
        ep = re.search(r'POST \S*/login(/\w+)?', b)
        who = ep and next((n for n in logins if re.search(r'(?<![\w.\-])%s(?![\w.\-])' % re.escape(n), b, re.I)), None)
        if not who: continue
        kind = {'/device': '手机', '/android': '手机', '/control': 'PC'}.get(ep.group(1) or '', ep.group(1) or '')
        ip = re.search(r'ip +: (\S+)', b); st = re.search(r'status=(\d+)', b)
        seen.append((b[9:17], kind + ' ' + who, st.group(1) if st else '?', re.sub(r'[.:][0-9a-fA-F]+$', '.*', ip.group(1)) if ip else '?'))
seen.sort()
p('  共 %d 次；来源网段：%s' % (len(seen), ' '.join('%s×%d' % x for x in collections.Counter(x[3] for x in seen).most_common(8))))
for x in seen[-60:]: p('    %s %s 状态%s %s' % x)

p('\n======== 6. 主服务器到节点（现在） ========')
for h in sorted(x for x in myhosts if x != '?'):
    o = out(['ping', '-c', '20', '-i', '0.2', '-W', '2', h], 40)[1].strip().splitlines()
    p('  %s(%s)：%s' % (node.get(h, '?'), h, ' | '.join(o[-2:]) or '没测成'))

p('\n======== 7. 后端日志（可能要等一两分钟） ========')
o = out(['docker', 'inspect', '-f', '{{.State.StartedAt}} 重启次数={{.RestartCount}}', 'ai-device-app'])[1].strip()
p('  后端本次启动（UTC，加 8 小时是北京时间）：%s' % (o or '没查到'))
d0 = datetime.datetime.strptime(DAY, '%Y-%m-%d') - datetime.timedelta(hours=8)
keys = sorted(toks | devs | {'user=' + x[1] + ',' for x in rows})
back = collections.Counter(); lines = []
if keys:
    pat = '\n'.join(keys + ['WS断开 =====']).encode()
    cmd = "exec 3<&0; timeout 150 docker logs -t --since %sZ --until %sZ ai-device-app 2>&1 </dev/null | LC_ALL=C grep -aF -f /dev/fd/3" % (d0.strftime('%Y-%m-%dT%H:%M:%S'), (d0 + datetime.timedelta(days=1)).strftime('%Y-%m-%dT%H:%M:%S'))
    allws = collections.Counter()
    for l in out(['bash', '-c', cmd], 170, pat)[1].splitlines():
        try: t = (datetime.datetime.strptime(l[:19], '%Y-%m-%dT%H:%M:%S') + datetime.timedelta(hours=8)).strftime('%H:%M:%S')
        except Exception: continue
        if 'WS断开 =====' in l: allws[t[:5]] += 1; continue
        for w, k in (('推流就绪', 'SRT开播'), ('[MediaMTX] 推流结束', 'SRT停播'), ('推流开始', 'SRS开播'), ('SRS回调 - 推流结束', 'SRS停播'), ('强制断流', '后端强制断流'),
                     ('鉴权失败', '推流鉴权失败'), ('sessionId=', 'WS断开'), ('踢', '被踢下线')):
            if w in l:
                nd = re.search(r'node=([\w.\-]+)', l); ct = re.search(r'clientType=(\w+)', l)
                k += '(' + ct.group(1) + ')' if ct else ''
                back[k] += 1; lines.append((t, k, node.get(nd.group(1), nd.group(1)) if nd else '')); break
    p('  这个账号：' + ('，'.join('%s %d' % x for x in back.most_common()) or '没有记录（容器更新过的话，更新前的日志已经没了）'))
    for x in lines[-60:]: p('    %s %s %s' % x)
    p('  全站同一分钟断开最多的时刻（很高 = 后端重启 / 主服务器网络问题）：' + ' '.join('%s=%d' % x for x in allws.most_common(8)))

p('\n======== 8. 初步判断 ========')
p('  网络断 %d 次，连不上节点 %d 次，切档重连 %d 次，相机没画面 %d 次，停播 %d 次' % (len(cuts), cnt['fail'], cnt['self'], cnt['cam'], cnt['end']))
if len(cuts) < 5: p('  手机日志里真正的网络断不多，客户说的掉线主要看第 3、5、7 段。')
elif together * 2 >= len(cuts): p('  一半以上的断线同节点别人也一起断 → 偏向节点或节点线路。')
elif alone * 2 >= len(cuts): p('  多数时候只有他一个人断，同节点别人正常 → 偏向他自己的手机 / 网络。')
else: p('  可对比的人太少，光凭这个定不了，要结合第 4 段每小时断线率看。')
p('\n查完了，把上面全部内容发给我。')
