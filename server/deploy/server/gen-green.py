#!/usr/bin/env python3
# 由 docker-compose.yml 的 app 服务生成 docker-compose.green.yml（ai-device-app-green，127.0.0.1:29999，
# 自己的 app-green.jar / logs-green，不自动重启）。docker-compose.yml 的 app 改了环境变量后重新跑一次。
import copy, yaml

c = yaml.safe_load(open('/opt/yql/docker-compose.yml', encoding='utf-8'))
a = copy.deepcopy(c['services']['app'])
a['container_name'] = 'ai-device-app-green'
a.pop('depends_on', None)
a['restart'] = 'no'
a['ports'] = ['127.0.0.1:29999:9999']
a['volumes'] = [v.replace('./app.jar:', './app-green.jar:').replace('./logs:', './logs-green:') for v in a['volumes']]
nets = a['networks'] if isinstance(a['networks'], list) else list(a['networks'])
out = {
    'services': {'app-green': a},
    'networks': {n: {'external': True, 'name': 'yql_' + n} for n in nets},
}
with open('/opt/yql/docker-compose.green.yml', 'w', encoding='utf-8') as f:
    f.write('# 由 gen-green.py 生成，别手改\n')
    yaml.safe_dump(out, f, allow_unicode=True, sort_keys=False, width=1000)
print('ok', a['ports'], a['volumes'])
