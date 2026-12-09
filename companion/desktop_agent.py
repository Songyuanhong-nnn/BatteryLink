#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
BatteryLink Desktop Agent（笔记本 / 台式机接入端）

与 Android 端 BatteryLink 使用同一 LAN 协议：
  UDP 9876 广播 announce（默认 30s 心跳）+ 响应 query
  JSON 报文：{"v":1,"magic":"BLNK","t":"announce","id":..,"name":..,"model":..,
              "os":..,"type":3,"bat":87,"chg":true,"ps":false,"ts":...}

依赖：pip install psutil
运行：python desktop_agent.py [--interval 30] [--name "我的笔记本"]
停止：Ctrl+C 或 kill

协议边界：
  - 仅提供 LAN 通道；笔记本无法安装 APK，也不做 BLE 外设广播（多数 PC 蓝牙栈
    不支持 BLE Peripheral）。手机/平板与 PC 处于同一热点或局域网即可互通。
  - 小米手环等穿戴设备无法运行本 Agent，也无法直连，见 README「接入边界」。
"""

import argparse
import json
import platform
import socket
import struct
import sys
import time

try:
    import psutil
except ImportError:
    print("缺少依赖 psutil，请先执行: pip install psutil", file=sys.stderr)
    sys.exit(1)

MAGIC = "BLNK"
PROTOCOL_VERSION = 1
DISCOVERY_PORT = 9876
DEVICE_TYPE_LAPTOP = 3
DEVICE_TYPE_DESKTOP = 5


def battery_info():
    bat = psutil.sensors_battery()
    if bat is None:
        return -1, False
    return int(bat.percent), bool(bat.power_plugged)


def node_id():
    mac = uuid_mac()
    return f"{platform.system()}-{mac[-6:].replace(':', '')}"


def uuid_mac():
    import uuid
    return ':'.join(f'{(uuid.getnode() >> ele) & 0xff:02x}' for ele in range(0, 48, 8)[::-1])


def build_message(msg_type, name):
    level, charging = battery_info()
    is_laptop = hasattr(psutil, "sensors_battery") and psutil.sensors_battery() is not None
    return {
        "v": PROTOCOL_VERSION,
        "magic": MAGIC,
        "t": msg_type,
        "id": node_id(),
        "name": name or (socket.gethostname() or "Desktop"),
        "model": f"{platform.system()} {platform.release()}",
        "os": f"{platform.system()} {platform.version()[:40]}",
        "type": DEVICE_TYPE_LAPTOP if is_laptop else DEVICE_TYPE_DESKTOP,
        "bat": level,
        "chg": charging,
        "ps": False,
        "ts": int(time.time() * 1000),
    }


def main():
    parser = argparse.ArgumentParser(description="BatteryLink desktop agent")
    parser.add_argument("--interval", type=int, default=30, help="心跳间隔秒数，默认 30")
    parser.add_argument("--name", type=str, default="", help="自定义设备名称")
    args = parser.parse_args()

    tx = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    tx.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)

    rx = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    rx.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    rx.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
    rx.bind(("", DISCOVERY_PORT))
    rx.settimeout(1.0)

    print(f"[BatteryLink] 启动：id={node_id()} name={args.name or socket.gethostname()} "
          f"interval={args.interval}s")
    print(f"[BatteryLink] 请将手机/平板与本机接入同一热点或局域网")

    last_announce = 0.0
    last_state = None

    try:
        while True:
            now = time.time()
            state = battery_info()
            # 状态变化立即上报（按需上报策略）
            if state != last_state:
                payload = json.dumps(build_message("announce", args.name)).encode("utf-8")
                tx.sendto(payload, ("255.255.255.255", DISCOVERY_PORT))
                last_state = state
                last_announce = now
            elif now - last_announce >= args.interval:
                payload = json.dumps(build_message("announce", args.name)).encode("utf-8")
                tx.sendto(payload, ("255.255.255.255", DISCOVERY_PORT))
                last_announce = now

            # 响应对端 query（新设备加入时立即拿到本机状态）
            try:
                data, addr = rx.recvfrom(4096)
                try:
                    msg = json.loads(data.decode("utf-8", errors="ignore"))
                except Exception:
                    msg = {}
                if msg.get("magic") == MAGIC and msg.get("t") == "query":
                    payload = json.dumps(build_message("announce", args.name)).encode("utf-8")
                    tx.sendto(payload, addr)
            except socket.timeout:
                pass
    except KeyboardInterrupt:
        print("\n[BatteryLink] 已停止")
    finally:
        tx.close()
        rx.close()


if __name__ == "__main__":
    main()
