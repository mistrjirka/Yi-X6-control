"""Loopback protocol integration tests; no physical camera required."""
import concurrent.futures
import json
import socket
import subprocess
import threading
import time
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
CP = "build/cli:tools/json-20240303.jar"

class Camera:
    def __init__(self, mode="normal"):
        self.mode=mode
        self.sock=socket.socket()
        self.sock.bind(("127.0.0.1",0)); self.sock.listen(1)
        self.port=self.sock.getsockname()[1]
        self.commands=[]; self.shots=[]; self.frames=0;self.files={"YDXJ0000.jpg"};self.cwd="/var/www/DCIM"
        self.config={"app_status":"vf","capture_mode":"burst quality","precise_cont_time":"2s",
                     "auto_power_off":"3 minutes","precise_cont_capturing":"off",
                     "precise_self_running":"off","sw_version":"mock {firmware}","sd_card_status":"insert",
                     "sdcard_need_format":"no-need","system_mode":"capture","preview_status":"off"}
        if mode=="recording":self.config["app_status"]="record"
        if mode in ("needs-format","format-reject"):self.config["sdcard_need_format"]="need"
        if mode=="missing":self.config["sd_card_status"]="remove"
        if mode=="video-mode":self.config["system_mode"]="record"
        self.original=dict(self.config)
        self.free=0 if mode=="full" else 60000000
        self.stop=threading.Event()
        self.write_lock=threading.Lock()
        self.native_thread=None
        self.err=None
        self.thread=threading.Thread(target=self.run,daemon=True); self.thread.start()
    def send(self,*objs):
        blob="".join(json.dumps(obj,separators=(",",":")) for obj in objs).encode()
        with self.write_lock:
            # fragment messages at a non-JSON boundary
            self.connection.sendall(blob[:5])
            self.connection.sendall(blob[5:])
    def photo(self):
        self.frames+=1
        name=f"YDXJ{self.frames:04}.jpg";self.files.add(name)
        if self.mode!="native-no-events":
            self.send({"msg_id":7,"type":"photo_taken","param":f"/tmp/fuse_d/DCIM/105MEDIA/{name}"})
    def native(self):
        if self.mode=="native-delayed-start":
            if self.stop.wait(.3):return
            self.send({"msg_id":7,"type":"start_photo_capture","param":"precise quality cont.;off"})
        self.photo()
        while not self.stop.wait(.5):
            if self.mode!="native-short" or self.frames<3:self.photo()
    def run(self):
        try:
            self.sock.settimeout(12)
            self.connection,_=self.sock.accept()
            self.connection.settimeout(12)
            with self.connection:
                data=""; decoder=json.JSONDecoder()
                while True:
                    b=self.connection.recv(4096)
                    if not b:break
                    data+=b.decode()
                    while data:
                        try:msg,end=decoder.raw_decode(data)
                        except json.JSONDecodeError:break
                        data=data[end:]
                        id=msg["msg_id"]; self.commands.append(id)
                        response={"msg_id":id,"rval":0}
                        if id!=257 and msg.get("token")!=42:raise AssertionError(msg)
                        if id==257:response["param"]=42
                        elif id==3:response["param"]=[{k:v} for k,v in self.config.items()]
                        elif id==13:response.update(type="adapter",param=100)
                        elif id==9:response["options"]=["0.5 sec","1.0 sec","2s","5s"]
                        elif id==5:response["param"]=64000000 if msg["type"]=="total" else self.free
                        elif id==4:
                            if self.mode=="format-reject":response["rval"]=-28
                            else:
                                self.config["sdcard_need_format"]="no-need"
                                self.free=64000000
                                if self.mode!="format-stale":self.files.clear()
                        elif id==1283:self.cwd=msg["param"];response["pwd"]=self.cwd
                        elif id==1282:
                            if self.mode=="native-no-list":
                                response["rval"]=-1
                            else:
                                response["listing"]=[{"105MEDIA/":"0 bytes|date"}] if self.cwd=="/var/www/DCIM" else [
                                    {name:"1024 bytes|date"} for name in sorted(self.files)]
                        elif id==259:
                            assert msg["param"]=="none_force",msg
                        elif id==260:pass
                        elif id==2:self.config[msg["type"]]=msg["param"]
                        elif id==769:
                            self.shots.append(time.monotonic())
                            assert self.config["system_mode"]=="capture",self.config
                            if self.mode=="reject28":
                                response["rval"]=-28
                            elif self.mode=="busy" and len(self.shots)==2:
                                response["rval"]=-21
                            elif self.config["capture_mode"]=="precise quality cont.":
                                self.stop.clear();self.native_thread=threading.Thread(target=self.native,daemon=True)
                                self.native_thread.start()
                            else:self.photo()
                        elif id==770:
                            self.stop.set()
                            if self.native_thread:self.native_thread.join(2)
                            self.send({"msg_id":7,"type":"precise_cont_complete"})
                        self.send(response)
                        if id==258:return
        except Exception as e:self.err=e
        finally:
            self.stop.set()
            if self.native_thread:self.native_thread.join(2)
            self.sock.close()
    def call(self,action):
        args=["cz.actioncam.MaintenanceProbe",action,str(self.port)] if action in ("format","preview") else ["cz.actioncam.Cli","127.0.0.1",action,str(self.port),"4","500","8000"]
        r=subprocess.run(["java","-cp",CP,*args],
                         cwd=ROOT,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True,timeout=18)
        self.thread.join(3)
        if self.err:raise self.err
        return r

def test_case(action,mode):
    cam=Camera(mode);r=cam.call(action)
    if action=="format":
        if mode=="needs-format":
            assert r.returncode==0 and cam.commands.count(4)==1 and "FORMAT COMPLETE" in r.stdout, r.stdout
            assert cam.config["sdcard_need_format"]=="no-need"
        else:
            assert r.returncode!=0,r.stdout
            assert cam.commands.count(4)==(1 if mode in ("format-reject","format-stale") else 0),cam.commands
        assert not cam.shots
    elif action=="preview":
        assert r.returncode==0,r.stdout
        assert cam.commands.count(259)==1 and cam.commands.count(260)==1,cam.commands
        assert cam.config==cam.original and not cam.shots and 4 not in cam.commands
    elif mode in ("recording","needs-format","missing","full"):
        assert r.returncode!=0 and not cam.shots and 2 not in cam.commands and 4 not in cam.commands, r.stdout
    elif mode=="reject28":
        assert r.returncode==0 and len(cam.shots)==1 and cam.frames==0 and "-28" in r.stdout and "No saved photos" in r.stdout,r.stdout
        assert cam.config==cam.original
    else:
        assert r.returncode==0,r.stdout
        assert cam.config==cam.original,(cam.config,cam.original)
        if action=="probe":assert cam.shots==[] and 2 not in cam.commands,r.stdout
        elif action=="direct-test":
            assert len(cam.shots)==(2 if mode=="busy" else 4),(cam.shots,r.stdout)
            gaps=[(b-a)*1000 for a,b in zip(cam.shots,cam.shots[1:])]
            assert max(abs(g-500) for g in gaps)<80,gaps
            assert cam.frames==(1 if mode=="busy" else 4),(cam.frames,r.stdout)
            print(f"{mode}: gaps {', '.join(f'{g:.1f}' for g in gaps)} ms, {cam.frames} saved")
        else:
            assert cam.commands.count(769)==1 and cam.commands.count(770)==1,cam.commands
            assert cam.frames==(3 if mode=="native-short" else 4),(cam.frames,r.stdout)
            if mode=="native-short":assert "Native count mismatch" in r.stdout,r.stdout
            if mode!="native-no-list":
                assert "JPEGs verified on SD" in r.stdout,r.stdout
            if mode=="native-no-events":assert "Event count 0, card count 4" in r.stdout,r.stdout
            if mode=="native-delayed-start":assert "start_photo_capture" in r.stdout,r.stdout
            if mode=="native-no-list":assert "Card inventory unavailable" in r.stdout,r.stdout
            print(f"{mode}: native {cam.frames} saved, stop acknowledged")
    print(f"PASS {action}/{mode}")

if __name__=="__main__":
    cases=[("probe","normal"),("direct-test","normal"),("direct-test","busy"),
           ("native-test","normal"),("native","native-short"),("direct-test","recording"),
           ("direct-test","needs-format"),("direct-test","missing"),("direct-test","full"),
           ("direct","reject28"),("direct-test","video-mode"),("format","needs-format"),
           ("format","missing"),("format","recording"),("format","format-reject"),("format","format-stale"),("preview","normal"),
           ("native-test","native-no-events"),("native-test","native-delayed-start"),("native-test","native-no-list")]
    with concurrent.futures.ThreadPoolExecutor(max_workers=6) as pool:
        for f in [pool.submit(test_case,*case) for case in cases]:f.result()
    print(f"{len(cases)}/{len(cases)} integration scenarios passed")
