#!/usr/bin/env python3
"""RPC 转发链路验证: 模拟一个会应答 JSON-RPC 的在线设备, 再走管理端接口下发命令。

用法: python3 rpc_relay_test.py <token>
"""

import json
import sys
import threading
import time
import urllib.request

import websocket

BASE_WS = "ws://localhost:9000/v1/providers/personal/join"
ADMIN = "http://localhost:9000/api/admin"
DEVICE_ID = "rpc-relay-test"


def admin_post(path, body, token):
    req = urllib.request.Request(
        f"{ADMIN}{path}",
        data=json.dumps(body).encode(),
        headers={"Content-Type": "application/json", "Authorization": f"Bearer {token}"},
    )
    return json.loads(urllib.request.urlopen(req).read())


def main():
    if len(sys.argv) != 2:
        print(__doc__)
        sys.exit(1)
    device_token = sys.argv[1]

    login_req = urllib.request.Request(
        f"{ADMIN}/auth/login",
        data=json.dumps({"username": "admin", "password": "admin123"}).encode(),
        headers={"Content-Type": "application/json"},
    )
    admin = json.loads(urllib.request.urlopen(login_req).read())["data"]["token"]

    # 模拟设备: 应答任意带 id 的请求(echo method + params), 模拟 tap 成功
    def on_message(ws, message):
        req = json.loads(message)
        if "id" not in req:
            return
        if req.get("method") == "tap":
            reply = {"id": req["id"], "status": "success", "result": "tap ok"}
        elif req.get("method") == "screenshot":
            reply = {"id": req["id"], "status": "success", "result": "aGVsbG8="}
        else:
            reply = {
                "id": req["id"],
                "status": "success",
                "result": {"echo": req.get("method"), "params": req.get("params", {})},
            }
        ws.send(json.dumps(reply))

    ws = websocket.WebSocketApp(
        BASE_WS,
        header=[
            f"Authorization: Bearer {device_token}",
            f"X-Device-ID: {DEVICE_ID}",
            "X-Device-Name: RPC Relay Test",
            "X-Device-Country: CN",
        ],
        on_message=on_message,
    )
    threading.Thread(target=ws.run_forever, daemon=True).start()
    time.sleep(1)

    checks = [
        ("ping 无参数", {"method": "ping"}, lambda r: r["status"] == "success"),
        ("tap 带坐标", {"method": "tap", "params": {"x": 100, "y": 200}},
         lambda r: r.get("result") == "tap ok"),
        ("state 带布尔参数", {"method": "state", "params": {"filter": False}},
         lambda r: r["result"]["echo"] == "state"),
        ("screenshot", {"method": "screenshot"}, lambda r: r.get("result") == "aGVsbG8="),
        ("未知方法透传", {"method": "whatever/xyz"}, lambda r: r["result"]["echo"] == "whatever/xyz"),
    ]
    failed = []
    for name, body, predicate in checks:
        response = admin_post("/devices/rpc", {"deviceId": DEVICE_ID, **body}, admin)
        if response["code"] != 0:
            print(f"[FAIL] {name} -> {response}")
            failed.append(name)
            continue
        data = response["data"]
        ok = predicate(data)
        print(f"[{'PASS' if ok else 'FAIL'}] {name} -> {json.dumps(data, ensure_ascii=False)[:90]}")
        if not ok:
            failed.append(name)

    ws.close()
    print()
    if failed:
        print(f"结果: {len(checks) - len(failed)}/{len(checks)} 通过, 失败: {failed}")
        sys.exit(1)
    print(f"结果: {len(checks)}/{len(checks)} 全部通过")


if __name__ == "__main__":
    main()
