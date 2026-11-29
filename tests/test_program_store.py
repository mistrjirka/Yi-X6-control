"""Simulate original Yi control/data sockets for restricted startup-file installation."""
import hashlib
import json
import socket
import subprocess
import threading
from pathlib import Path

ROOT=Path(__file__).resolve().parents[1]
CP="build/cli:tools/json-20240303.jar"
OPTIONS={
    "system_default_mode":["record","capture"],
    "capture_default_mode":["precise quality","precise quality cont.","burst quality"],
    "auto_power_off":["3 minutes","off"],
    "precise_cont_time":["2 sec","0.5 sec"],
    "photo_size":["8M","12M"],
}
def listen():
    s=socket.socket()
    s.bind(("127.0.0.1",0));s.listen(4);s.settimeout(10)
    return s
class Mock:
    def __init__(self,mode):
        self.mode=mode
        self.control=listen();self.data=listen()
        self.port=self.control.getsockname()[1];self.data_port=self.data.getsockname()[1]
        self.settings={"hw_version":"YDXJ_v26L","sw_version":"YDXJv26L_1.5.6","app_status":"idle",
                       "sd_card_status":"insert","sdcard_need_format":"no-need",
                       **{k:v[0] for k,v in OPTIONS.items()}}
        self.original=dict(self.settings)
        self.files={"autoexec.ash":b"unknown user script\n"} if mode=="foreign" else {}
        self.writes=0;self.changes=0;self.error=None;self.order=[]
        self.thread=threading.Thread(target=self.run,daemon=True);self.thread.start()
    def run(self):
        try:
            with self.control, self.data, self.control.accept()[0] as c:
                c.settimeout(10);decoder=json.JSONDecoder();buf=""
                def send(o):c.sendall(json.dumps(o,separators=(",",":")).encode())
                while True:
                    data=c.recv(4096)
                    if not data:return
                    buf+=data.decode()
                    while buf:
                        try:q,end=decoder.raw_decode(buf)
                        except json.JSONDecodeError:break
                        buf=buf[end:];cmd=q["msg_id"];r={"msg_id":cmd,"rval":0}
                        if cmd==257:r["param"]=42
                        elif cmd==258:send(r);return
                        elif cmd==3:r["param"]=[{k:v} for k,v in self.settings.items()]
                        elif cmd==9:r["options"]=OPTIONS.get(q["param"],[])
                        elif cmd==2:
                            key=q["type"];value=q["param"]
                            self.changes+=1
                            assert value in OPTIONS[key],q
                            if not(self.mode=="mismatch" and key=="photo_size" and value=="12M"):
                                self.settings[key]=value
                        elif cmd==1283:assert q["param"]=="/tmp/fuse_d"
                        elif cmd==1282:r["listing"]=[{k:f"{len(v)} bytes|2026-11-29"} for k,v in self.files.items()]
                        elif cmd==1286:
                            self.writes+=1
                            name=q["param"];assert name not in self.files
                            assert name=="autoexec.ash" or self.mode.startswith("daily")
                            self.order.append(name)
                            with self.data.accept()[0] as d:
                                d.settimeout(5);send(r);raw=b""
                                while len(raw)<q["size"]:
                                    part=d.recv(q["size"]-len(raw))
                                    if not part:raise EOFError("Upload ended early")
                                    raw+=part
                                assert hashlib.md5(raw).hexdigest()==q["md5sum"]
                                self.files[name]=raw+(b"tamper" if self.mode=="tamper" or (self.mode=="daily-tamper" and name.endswith(".SH")) else b"")
                                send({"msg_id":7,"type":"put_file_complete"})
                            continue
                        elif cmd==1285:
                            raw=self.files[q["param"]]
                            assert q["fetch_size"]==len(raw)
                            with self.data.accept()[0] as d:
                                send(r);d.sendall(raw)
                                send({"msg_id":7,"type":"get_file_complete"})
                            continue
                        else:raise AssertionError(q)
                        send(r)
        except Exception as e:self.error=e

for mode in ("install","foreign","mismatch","tamper","daily","daily-tamper"):
    camera=Mock(mode)
    r=subprocess.run(["java","-cp",CP,"cz.actioncam.ProgramStoreProbe",str(camera.port),str(camera.data_port),mode],cwd=ROOT,
                     stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True,timeout=25)
    camera.thread.join(3)
    assert r.returncode==0,(mode,r.stdout)
    assert camera.error is None,(mode,camera.error)
    if mode=="install":
        assert camera.writes==1 and camera.settings["photo_size"]=="12M"
        assert b"sleep 58" in camera.files["autoexec.ash"]
    elif mode=="daily":
        assert camera.writes==3 and camera.order[-1]=="autoexec.ash"
        assert b"autonomous v2" in camera.files["autoexec.ash"]
    else:
        assert camera.settings==camera.original,(mode,camera.settings)
        if mode=="foreign":assert camera.writes==0 and camera.changes==0 and camera.files["autoexec.ash"]==b"unknown user script\n"
        if mode=="mismatch":assert camera.writes==0
        if mode=="tamper":assert camera.writes==1 and "Do not reboot" in r.stdout
        if mode=="daily-tamper":assert "autoexec.ash" not in camera.files and camera.writes==2
    print("PASS startup-file "+mode)
print("6/6 startup-file protocol cases passed")
