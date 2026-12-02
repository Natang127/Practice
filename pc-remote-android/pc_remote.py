"""
PC Remote - see and control your PC from your phone. No AI, no cloud.

Run:  python pc_remote.py
Then open the address it prints on your phone (same Wi-Fi), or use
Tailscale to reach it from anywhere.
"""
import ctypes, io, json, os, secrets, socket, sys, time

try:  # make coordinates match real pixels on scaled displays
    ctypes.windll.shcore.SetProcessDpiAwareness(2)
except Exception:
    try:
        ctypes.windll.user32.SetProcessDPIAware()
    except Exception:
        pass

import mss
import pyautogui
from flask import Flask, Response, abort, jsonify, request
from PIL import Image, ImageDraw

pyautogui.FAILSAFE = False   # don't crash if the mouse hits a corner
pyautogui.PAUSE = 0

PORT = int(os.environ.get("PCREMOTE_PORT", "8765"))
HERE = os.path.dirname(os.path.abspath(__file__))
KEY_FILE = os.path.join(HERE, "password.txt")

if os.path.exists(KEY_FILE):
    PASSWORD = open(KEY_FILE).read().strip()
else:
    PASSWORD = secrets.token_urlsafe(9)
    open(KEY_FILE, "w").write(PASSWORD)

app = Flask(__name__)
sct = mss.mss()


def check():
    if request.args.get("k") != PASSWORD and request.headers.get("X-Key") != PASSWORD:
        abort(401)


def screen_size():
    m = sct.monitors[1]
    return m["left"], m["top"], m["width"], m["height"]


@app.route("/")
def index():
    return open(os.path.join(HERE, "client.html"), encoding="utf-8").read()


@app.route("/frame")
def frame():
    check()
    w = max(200, min(3840, int(request.args.get("w", 1000))))
    q = max(20, min(95, int(request.args.get("q", 55))))
    left, top, sw, sh = screen_size()
    shot = sct.grab({"left": left, "top": top, "width": sw, "height": sh})
    img = Image.frombytes("RGB", shot.size, shot.bgra, "raw", "BGRX")
    # draw the mouse cursor (screen grabs don't include it)
    try:
        mx, my = pyautogui.position()
        d = ImageDraw.Draw(img)
        r = max(6, sw // 150)
        mx -= left; my -= top
        d.ellipse([mx - r, my - r, mx + r, my + r], outline=(255, 40, 40), width=3)
        d.ellipse([mx - 2, my - 2, mx + 2, my + 2], fill=(255, 40, 40))
    except Exception:
        pass
    if w < sw:
        img = img.resize((w, int(sh * w / sw)), Image.BILINEAR)
    buf = io.BytesIO()
    img.save(buf, "JPEG", quality=q)
    return Response(buf.getvalue(), mimetype="image/jpeg",
                    headers={"Cache-Control": "no-store"})


@app.route("/input", methods=["POST"])
def inp():
    check()
    e = request.get_json(force=True)
    t = e.get("type")
    left, top, sw, sh = screen_size()

    def pos():
        return left + int(e["x"] * sw), top + int(e["y"] * sh)

    try:
        if t == "move":
            x, y = pos(); pyautogui.moveTo(x, y)
        elif t == "click":
            x, y = pos()
            pyautogui.click(x, y, clicks=int(e.get("clicks", 1)),
                            button=e.get("button", "left"))
        elif t == "down":
            x, y = pos(); pyautogui.moveTo(x, y); pyautogui.mouseDown(button=e.get("button", "left"))
        elif t == "up":
            x, y = pos(); pyautogui.moveTo(x, y); pyautogui.mouseUp(button=e.get("button", "left"))
        elif t == "scroll":
            pyautogui.scroll(int(e["amount"]))
        elif t == "key":
            pyautogui.press(e["key"])
        elif t == "hotkey":
            pyautogui.hotkey(*e["keys"])
        elif t == "text":
            pyautogui.write(e["text"], interval=0.01)
        else:
            abort(400)
    except pyautogui.PyAutoGUIException as ex:
        return jsonify(ok=False, error=str(ex)), 400
    return jsonify(ok=True)


def lan_ip():
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        s.connect(("10.255.255.255", 1))
        return s.getsockname()[0]
    except Exception:
        return "127.0.0.1"
    finally:
        s.close()


if __name__ == "__main__":
    ip = lan_ip()
    print("\n=== PC Remote running ===")
    print(f"Open on your phone:  http://{ip}:{PORT}")
    print(f"Password:            {PASSWORD}")
    print("(From outside your home Wi-Fi: install Tailscale on both and use the PC's Tailscale IP.)\n")
    app.run(host="0.0.0.0", port=PORT, threaded=True)
