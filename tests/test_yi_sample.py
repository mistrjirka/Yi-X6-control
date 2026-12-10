"""A strict Yi control fixture. Size must come from a newly saved JPEG."""
import json
import socket
import subprocess
import threading
from pathlib import Path

ROOT=Path(__file__).resolve().parents[1]
CP="build/cli:tools/json-20240303.jar"

def exercise(scenario):
    listener=socket.socket()
    listener.bind(("127.0.0.1",0));listener.listen(1);listener.settimeout(10)
    port=listener.getsockname()[1]
    settings={"system_mode":"record","capture_mode":"precise quality cont.","photo_size":"8M",
              "photo_quality":"super fine","app_status":"idle","sd_card_status":"insert",
              "sdcard_need_format":"no-need","camera_clock":"2008-01-01 00:00:00"}
    if scenario=="busy":settings["app_status"]="recording"
    original=dict(settings)
    photos={"YDXJ0001.JPG":1234}
    commands=[];errors=[]

    def serve():
        cwd=""
        try:
            with listener,listener.accept()[0] as c:
                c.settimeout(10);decoder=json.JSONDecoder();buf=""
                def send(o):c.sendall(json.dumps(o,separators=(",",":")).encode())
                while True:
                    data=c.recv(4096)
                    if not data:return
                    buf+=data.decode()
                    while buf:
                        try:q,end=decoder.raw_decode(buf)
                        except json.JSONDecodeError:break
                        buf=buf[end:];cmd=q["msg_id"];commands.append(q)
                        r={"msg_id":cmd,"rval":0}
                        if cmd==257:r["param"]=42
                        elif cmd==258:send(r);return
                        elif cmd==3:r["param"]=[{k:v} for k,v in settings.items()]
                        elif cmd==5:r["param"]=30000000
                        elif cmd==2:
                            assert q["type"] in settings
                            if scenario!="clock-reject":settings[q["type"]]=q["param"]
                        elif cmd==1:
                            assert q["type"]=="camera_clock";r["param"]=settings["camera_clock"]
                        elif cmd==1283:cwd=q["param"];r["pwd"]=cwd
                        elif cmd==1282:
                            r["listing"]=[{"100MEDIA/":"0 bytes|2026-11-29"}] if cwd=="/var/www/DCIM" else [
                                {name:f"{size} bytes|2026-11-29 12:00:00"} for name,size in photos.items()]
                        elif cmd==769:
                            assert settings["system_mode"]=="capture" and settings["capture_mode"]=="precise quality"
                            assert settings["photo_size"]=="12M"
                            photos["YDXJ0002.JPG"]=2870123
                            if scenario=="ambiguous":photos["YDXJ0003.JPG"]=1000
                        else:raise AssertionError(q)
                        send(r)
        except Exception as e:errors.append(e)

    thread=threading.Thread(target=serve,daemon=True);thread.start()
    result=subprocess.run(["java","-cp",CP,"cz.actioncam.YiPhotoSampleProbe",str(port),scenario],cwd=ROOT,
                          text=True,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,timeout=40)
    thread.join(3)
    assert result.returncode==0,(scenario,result.stdout)
    assert not errors,(scenario,errors)
    captures=[q for q in commands if q["msg_id"]==769]
    assert len(captures)==(1 if scenario in ("sample","ambiguous") else 0)
    if scenario.startswith("clock-"):
        assert len([q for q in commands if q["msg_id"]==2])==1
    else:
        assert settings==original,(scenario,settings)
        if scenario=="sample":assert photos["YDXJ0002.JPG"]==2870123
    print("PASS Yi "+scenario)

if __name__=="__main__":
    for scenario in ("sample","ambiguous","unsupported","busy","clock-sync","clock-reject"):exercise(scenario)
    print("6/6 Yi photo-size and clock protocol cases passed")
