#!/usr/bin/env python3
"""企微全链路闭环冒烟测试(无需真机): 模拟一台设备接入 back-paw 网关,
接收 wecom/op/execute 下发, 回报 WECOM_OP_RESULT, 验证任务三态闭环。

用法:
  1. 管理台创建设备令牌 (front-paw 令牌管理页或 /api/admin/tokens)
  2. python3 scripts/wecom_smoke_test.py <deviceToken> [deviceId]

验证链路:
  POST /api/admin/wecom/messages
    → 网关 WS 下发 wecom/op/execute (本脚本回 202 受理)
    → 任务 DISPATCHED → 本脚本回 events/device WECOM_OP_RESULT(SENT)
    → 任务终态 SENT + 消息落库(message_record direction=out)
"""
import json
import sys
import threading
import time
import urllib.request

import websocket  # pip install websocket-client

BASE = "http://127.0.0.1:9000"
WS_URL = "ws://127.0.0.1:9000/v1/providers/personal/join"
ADMIN_USER, ADMIN_PASS = "admin", "admin123"


def admin_token() -> str:
    req = urllib.request.Request(
        BASE + "/api/admin/auth/login",
        data=json.dumps({"username": ADMIN_USER, "password": ADMIN_PASS}).encode(),
        headers={"Content-Type": "application/json"},
    )
    body = json.load(urllib.request.urlopen(req))
    assert body["code"] == 0, body
    return body["data"]["token"]


def api(method: str, path: str, token: str, body: dict | None = None):
    req = urllib.request.Request(
        BASE + path,
        data=json.dumps(body).encode() if body is not None else None,
        headers={"Content-Type": "application/json", "Authorization": f"Bearer {token}"},
        method=method,
    )
    try:
        resp = urllib.request.urlopen(req)
    except urllib.error.HTTPError as e:
        resp = e
    return json.load(resp)


def wait_task_terminal(admin: str, task_id: str, timeout=30) -> dict:
    deadline = time.time() + timeout
    while time.time() < deadline:
        data = api("GET", f"/api/admin/wecom/tasks?pageSize=50", admin)
        for t in data["data"]["list"]:
            if t["taskId"] == task_id:
                if t["status"] not in ("QUEUED", "DISPATCHED"):
                    return t
        time.sleep(1)
    raise TimeoutError(f"task {task_id} not terminal in {timeout}s")


def main() -> int:
    device_token = sys.argv[1]
    device_id = sys.argv[2] if len(sys.argv) > 2 else "smoke-device"

    admin = admin_token()

    ws = websocket.WebSocket()
    ws.connect(WS_URL, header={
        "Authorization": f"Bearer {device_token}",
        "X-Device-ID": device_id,
        "X-Device-Name": "smoke-tester",
    })
    print(f"[device] connected as {device_id}")

    def rpc_server():
        while True:
            frame = json.loads(ws.recv())
            method = frame.get("method")
            rid = frame.get("id")
            if method == "wecom/op/execute":
                params = frame.get("params", {})
                print(f"[device] op dispatched: {params.get('opType')} task={params.get('taskId')}")
                ws.send(json.dumps({"id": rid, "status": "success",
                                    "result": {"queued": True, "taskId": params.get("taskId")}}))
                # 模拟设备端执行 2 秒后回报成功
                def report():
                    time.sleep(2)
                    result = {
                        "type": "WECOM_OP_RESULT",
                        "timestamp": int(time.time() * 1000),
                        "payload": {
                            "taskId": params.get("taskId"),
                            "opType": params.get("opType"),
                            "status": "SENT",
                        },
                    }
                    ws.send(json.dumps({"method": "events/device", "params": result}))
                    print(f"[device] result reported: {params.get('taskId')} SENT")
                threading.Thread(target=report, daemon=True).start()
            elif method == "ping":
                ws.send(json.dumps({"id": rid, "status": "success", "result": "pong"}))

    threading.Thread(target=rpc_server, daemon=True).start()

    # 1. 注册账号
    api("POST", "/api/admin/wecom/accounts", admin,
        {"deviceId": device_id, "accountName": "冒烟机器人"})
    print(f"[admin] account upserted")

    # 2. 提交发送任务
    data = api("POST", "/api/admin/wecom/messages", admin,
               {"deviceId": device_id, "receiver": "冒烟客户", "receiverType": "contact",
                "content": f"冒烟测试 {int(time.time())}"})
    assert data["code"] == 0, f"submit failed: {data}"
    task_id = data["data"]["taskId"]
    print(f"[admin] task submitted: {task_id}")

    # 3. 等待终态
    task = wait_task_terminal(admin, task_id)
    print(f"[admin] task terminal: {task['status']} error={task['error']}")
    assert task["status"] == "SENT", f"expected SENT, got {task['status']} ({task['error']})"

    # 4. 验证发出的消息落库
    inbox = api("GET", "/api/admin/wecom/inbox?deviceId=" + device_id, admin)
    outs = [m for m in inbox["data"]["list"] if m["direction"] == "out" and m["taskId"] == task_id]
    assert outs, "out message not recorded"
    print(f"[admin] out message recorded: {outs[0]['content']}")

    print("\n✅ 全链路闭环通过: 提交 → 下发 → 设备受理 → 结果回报 → SENT → 消息落库")
    ws.close()
    return 0


if __name__ == "__main__":
    sys.exit(main())
