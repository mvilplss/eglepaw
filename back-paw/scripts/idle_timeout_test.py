#!/usr/bin/env python3
"""back-paw 连接空闲超时验证。

用法:
  python3 idle_timeout_test.py <token> keepalive   # 模拟app心跳: 每25s发ping, 设备应持续在线
  python3 idle_timeout_test.py <token> silent      # 模拟异常断开: 连接后完全静默, 应在~120s内转离线

原理: app-paw 客户端每30s自动发协议层 ping(java_websocket connectionLostTimeout=30),
服务端容器 idle 超时120s —— 有心跳则永不误杀, 无心跳则120s内被容器关闭并转离线。
"""

import json
import sys
import time
import urllib.request

import websocket

BASE_WS = "ws://localhost:9000/v1/providers/personal/join"
ADMIN = "http://localhost:9000/api/admin"


def admin_token():
    req = urllib.request.Request(
        f"{ADMIN}/auth/login",
        data=json.dumps({"username": "admin", "password": "admin123"}).encode(),
        headers={"Content-Type": "application/json"},
    )
    return json.loads(urllib.request.urlopen(req).read())["data"]["token"]


def device_online(admin, device_id):
    req = urllib.request.Request(f"{ADMIN}/devices?pageSize=100")
    req.add_header("Authorization", f"Bearer {admin}")
    data = json.loads(urllib.request.urlopen(req).read())["data"]["list"]
    device = next((d for d in data if d["deviceId"] == device_id), None)
    return device["online"] if device else None


def main():
    if len(sys.argv) != 3 or sys.argv[2] not in ("keepalive", "silent"):
        print(__doc__)
        sys.exit(1)
    token = sys.argv[1]
    scenario = sys.argv[2]
    device_id = f"idle-test-{scenario}"

    admin = admin_token()
    ws = websocket.create_connection(
        BASE_WS,
        header=[
            f"Authorization: Bearer {token}",
            f"X-Device-ID: {device_id}",
            "X-Device-Name: Idle Test",
            "X-Device-Country: CN",
        ],
        timeout=5,
    )
    print(f"connected as {device_id}, online={device_online(admin, device_id)}")
    started = time.time()

    if scenario == "keepalive":
        # 模拟 app-paw 心跳: 每25s发协议层 ping, 持续165s(超过idle阈值120s)
        ok = True
        while time.time() - started < 165:
            ws.ping()
            time.sleep(25)
            state = device_online(admin, device_id)
            elapsed = int(time.time() - started)
            print(f"t+{elapsed}s online={state}")
            if state is not True:
                ok = False
        print("RESULT:", "PASS 心跳连接持续在线, 未被误杀" if ok else "FAIL 心跳连接被误杀")
        ws.close()
        sys.exit(0 if ok else 1)

    # silent: 静默连接(不发心跳不发close), 轮询直到离线
    while time.time() - started < 150:
        time.sleep(5)
        state = device_online(admin, device_id)
        if state is False:
            elapsed = int(time.time() - started)
            print(f"t+{elapsed}s online=False")
            print(f"RESULT: {'PASS' if elapsed <= 125 else 'FAIL'} 静默连接在 {elapsed}s 后转离线 (期望<=125s)")
            sys.exit(0 if elapsed <= 125 else 1)
    print("RESULT: FAIL 150s 后仍在线, idle 超时未生效")
    sys.exit(1)


if __name__ == "__main__":
    main()
