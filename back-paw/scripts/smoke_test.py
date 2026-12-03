#!/usr/bin/env python3
"""back-paw 设备网关冒烟测试: 模拟 app-paw 反向 WebSocket 连接。

用法:
  python3 smoke_test.py <token>

覆盖场景:
  1. 无效 token 握手被拒绝 (HTTP 401)
  2. 未携带 X-Device-ID 被拒绝 (HTTP 401)
  3. 有效 token + 设备头连接成功, ping 有应答
  4. 同一 token 后连顶掉先连 (旧连接被关闭)
  5. 管理端禁用 token 后在线连接被踢断
"""

import json
import sys
import time

import websocket

BASE_WS = "ws://localhost:9000/v1/providers/personal/join"
ADMIN = "http://localhost:9000/api/admin"

results = []


def check(name: str, ok: bool, detail: str = ""):
    results.append((name, ok))
    mark = "PASS" if ok else "FAIL"
    print(f"[{mark}] {name}" + (f"  -> {detail}" if detail else ""))


def headers(token, device_id):
    return [
        f"Authorization: Bearer {token}",
        f"X-Device-ID: {device_id}",
        "X-Device-Name: Smoke Phone",
        "X-Device-Country: CN",
    ]


def expect_rejected(name: str, hdrs):
    try:
        websocket.create_connection(BASE_WS, header=hdrs, timeout=5)
        check(name, False, "连接竟然成功了")
        return
    except websocket.WebSocketBadStatusException as e:
        check(name, e.status_code == 401, f"http status={e.status_code}")
    except Exception as e:
        check(name, False, repr(e))


def main():
    if len(sys.argv) != 2:
        print(__doc__)
        sys.exit(1)
    token = sys.argv[1]

    # 1. 无效 token
    expect_rejected("无效 token 握手被拒绝(401)", headers("bad-token", "dev-x"))

    # 2. 缺少设备 ID
    expect_rejected("缺少 X-Device-ID 被拒绝(401)", [f"Authorization: Bearer {token}"])

    # 3. 有效连接 + ping/pong
    ws = websocket.create_connection(BASE_WS, header=headers(token, "smoke-device-1"), timeout=5)
    ws.send(json.dumps({"id": "smoke-1", "method": "ping"}))
    reply = json.loads(ws.recv())
    check("有效 token 连接且 ping 应答", reply.get("status") == "success" and reply.get("result") == "pong", str(reply))

    # 不支持的方法应返回 error 且带原 id
    ws.send(json.dumps({"id": "smoke-2", "method": "tap", "params": {"x": 1, "y": 2}}))
    reply = json.loads(ws.recv())
    check("未支持方法返回 error 应答", reply.get("status") == "error" and reply.get("id") == "smoke-2", str(reply))

    # 4. 同一 token 新连接顶掉旧连接
    ws_new = websocket.create_connection(BASE_WS, header=headers(token, "smoke-device-2"), timeout=5)
    closed_by_server = False
    try:
        ws.settimeout(5)
        data = ws.recv()
        closed_by_server = data == "" or not ws.connected
    except Exception:
        closed_by_server = not ws.connected
    check("同一 token 后连顶掉先连", closed_by_server and ws_new.connected,
          f"old connected={ws.connected}, new connected={ws_new.connected}")

    # 5. 管理端禁用 token 踢断在线连接
    import urllib.request

    login_req = urllib.request.Request(
        f"{ADMIN}/auth/login",
        data=json.dumps({"username": "admin", "password": "admin123"}).encode(),
        headers={"Content-Type": "application/json"},
    )
    login = json.loads(urllib.request.urlopen(login_req).read())
    admin_token = login["data"]["token"]
    list_req = urllib.request.Request(f"{ADMIN}/tokens?pageSize=50")
    list_req.add_header("Authorization", f"Bearer {admin_token}")
    tokens = json.loads(urllib.request.urlopen(list_req).read())
    target = next((t for t in tokens["data"]["list"] if t["token"] == token), None)
    if target is None:
        check("禁用令牌踢断在线连接", False, "未在令牌列表中找到目标令牌")
    else:
        # 先启用(前面禁用过的话)再禁用, 确保当前 ws_new 在线
        status_req = urllib.request.Request(
            f"{ADMIN}/tokens/{target['id']}/status",
            data=json.dumps({"status": 0}).encode(),
            headers={"Content-Type": "application/json", "Authorization": f"Bearer {admin_token}"},
            method="PUT",
        )
        urllib.request.urlopen(status_req).read()
        kicked = False
        try:
            ws_new.settimeout(5)
            data = ws_new.recv()
            kicked = data == "" or not ws_new.connected
        except Exception:
            kicked = not ws_new.connected
        check("禁用令牌后在线连接被踢断", kicked, f"connected={ws_new.connected}")

    for sock in (ws, ws_new):
        try:
            sock.close()
        except Exception:
            pass

    print()
    failed = [name for name, ok in results if not ok]
    if failed:
        print(f"结果: {len(results) - len(failed)}/{len(results)} 通过, 失败: {failed}")
        sys.exit(1)
    print(f"结果: {len(results)}/{len(results)} 全部通过")


if __name__ == "__main__":
    main()
