# -*- coding: utf-8 -*-
# SRT码停用前看影响：谁会变、变成什么样。只有 SELECT，不改任何东西。
# 用法（在主服务器上跑）： python3 - [要单独看的账号，默认 qaz13658]
import os, re, subprocess, sys

ACC = sys.argv[1] if len(sys.argv) > 1 else 'qaz13658'
if not re.match(r'^[A-Za-z0-9_.\-]{2,50}$', ACC):
    sys.exit('账号只能是字母数字')
try:
    sys.stdout = open(1, 'w', encoding='utf-8', errors='replace', closefd=False)
except Exception:
    pass

if os.environ.get('YQL_MYSQL'):
    CMD = os.environ['YQL_MYSQL'].split()
else:
    names = subprocess.run(['docker', 'ps', '--format', '{{.Names}}'], stdout=subprocess.PIPE, timeout=20).stdout.decode().split()
    CMD = ['docker', 'exec', '-i', [n for n in names if 'mysql' in n.lower()][0], 'sh', '-c',
           'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot -N --default-character-set=utf8mb4']

def run(text):
    r = subprocess.run(CMD, input=text.encode(), stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=60)
    if r.returncode:
        sys.exit('查询失败：' + r.stderr.decode(errors='replace').strip()[:300])
    return [l.split('\t') for l in r.stdout.decode(errors='replace').splitlines()]

DB = run("SELECT table_schema FROM information_schema.tables WHERE table_name='srt_node' AND table_schema NOT IN ('mysql','sys') LIMIT 1;")[0][0]
def q(sql):
    return run('USE `%s`; %s;' % (DB, sql))

JOIN = " FROM users u LEFT JOIN activation_codes c ON c.id = u.activation_code_id "
VALID = "(u.activated = 1 AND u.activation_expire_at > NOW())"
LV5 = "COALESCE((" + VALID + " AND u.activation_level >= 5 AND (u.referral_trial_expire_at IS NULL OR u.referral_trial_expire_at <= NOW())), 0)"
DAILY = "COALESCE((" + VALID + " AND c.code_type <=> 3 AND (u.activation_time IS NULL OR u.activation_expire_at <= u.activation_time + INTERVAL 7 DAY)), 0)"
FLAG = "COALESCE((u.srt_full_activated = 1 AND (u.srt_full_expire_at IS NULL OR u.srt_full_expire_at > NOW())), 0)"
CODE = "COALESCE((" + FLAG + " AND NOT (u.srt_full_free <=> 0)), 0)"
COLS = "u.id, u.username, u.nickname, u.activation_level, u.activation_expire_at, u.srt_full_expire_at, c.agent_username"

def show(title, where, limit=40):
    n = q("SELECT COUNT(*)" + JOIN + "WHERE " + where)[0][0]
    print('\n======== %s：%s 个 ========' % (title, n))
    for r in q("SELECT " + COLS + JOIN + "WHERE " + where + " ORDER BY u.id DESC LIMIT %d" % limit) if n != '0' else []:
        print('  id=%s %s（%s）等级%s 会员到期 %s | SRT到期 %s | 代理 %s' % tuple('-' if x == 'NULL' else x for x in r))

print('======== 1. 账号 %s ========' % ACC)
for r in q("SELECT u.id, u.username, u.nickname, u.activation_level, u.activation_time, u.activation_expire_at, u.srt_full_activated, u.srt_full_free,"
           " u.srt_full_activation_time, u.srt_full_expire_at, c.code_type, " + LV5 + ", " + DAILY + ", " + CODE + JOIN +
           "WHERE u.username = '%s' OR u.nickname = '%s' LIMIT 5" % (ACC, ACC)):
    print('  id=%s 账号=%s 昵称=%s 等级=%s 会员 %s ~ %s' % tuple(r[:6]))
    print('  SRT标记=%s 来源=%s（1=SRT码或后台手动开，0=跟原画质/日卡开的） SRT %s ~ %s 会员码类型=%s' % (r[6], r[7], r[8], r[9], r[10]))
    print('  改完以后：%s' % ('全部档位能用' if '1' in r[11:14] else '只能用会员等级对应的档位，不再显示 SRT 已开通'))

show('2. 原画质会员现在用不了 1920×1440 以上，改完就能用', LV5 + " AND NOT " + FLAG)
show('3. 不是原画质但现在还能用全部档位（降级后没关掉的），改完就不能用了', FLAG + " AND u.srt_full_free <=> 0 AND NOT " + LV5 + " AND NOT " + DAILY)
show('4. 以前单独开的 SRT码还没到期，改完照样用到到期', CODE + " AND NOT " + LV5 + " AND NOT " + DAILY)

print('\n======== 5. 代理手里还剩的 SRT全码配额 / 没用掉的 SRT码 ========')
for r in q("SELECT id, username, nickname, quota_srt_full FROM agents WHERE quota_srt_full > 0 ORDER BY quota_srt_full DESC LIMIT 40"):
    print('  代理 id=%s %s（%s）剩配额 %s 个' % tuple(r))
for r in q("SELECT agent_username, COUNT(*) FROM activation_codes WHERE code_type = 5 AND status = 0 AND expire_at > NOW() GROUP BY agent_username"):
    print('  代理 %s 已生成没用的 SRT码 %s 张' % tuple(r))
print('\n查完了，把上面全部内容发给我。')
