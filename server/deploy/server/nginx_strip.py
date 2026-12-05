#!/usr/bin/env python3
# 宿主机 nginx 转给 127.0.0.1:9999、容器 nginx 转给后端的每个 location 都清空 X-Peer-IP（只有 9999 入口写这个头）；
# 容器 nginx 改经宿主机 172.18.0.1:9999 转发（切不停机部署后，9999 由宿主机 nginx 按当前容器转发）
import re, shutil, sys

def patch(path, pattern, new_target=None):
    src = open(path, encoding='utf-8').read()
    if 'X-Peer-IP' in src:
        print('skip (already)', path)
        return
    shutil.copy2(path, '/opt/yql/backup/zero_20261104/' + path.strip('/').replace('/', '_'))
    out, n = [], 0
    for line in src.splitlines(keepends=True):
        m = re.match(r'^(\s*)proxy_pass ' + pattern + r';', line)
        if m:
            if new_target:
                line = line.replace(re.search(pattern, line).group(0), new_target)
            out.append(line)
            out.append(m.group(1) + 'proxy_set_header X-Peer-IP "";\n')
            n += 1
        else:
            out.append(line)
    open(path, 'w', encoding='utf-8').write(''.join(out))
    print('patched', path, n)

patch('/etc/nginx/conf.d/yql.conf', r'http://127\.0\.0\.1:9999')
patch('/etc/nginx/conf.d/yql-ssl.conf', r'http://127\.0\.0\.1:9999')
patch('/opt/yql/docker/nginx/conf.d/default.conf', r'http://app:9999', 'http://172.18.0.1:9999')
