"""Mock original Yi with a 50-entry listing cap and preserved non-media files."""
import json, socket, subprocess, threading
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
CP="build/cli:tools/json-20240303.jar"

def check(mode):
    s=socket.socket();s.bind(("127.0.0.1",0));s.listen();s.settimeout(10)
    files={"105MEDIA":{f"YDXJ{i:04}.jpg" for i in range(1,63)},"106MEDIA":{"movie.mp4","notes.txt"}}
    original={k:set(v) for k,v in files.items()};writes=[];errors=[]
    def serve():
        try:
            c,_=s.accept()
            with c:
                c.settimeout(10);data="";cwd="";decoder=json.JSONDecoder()
                while True:
                    b=c.recv(4096)
                    if not b:break
                    data+=b.decode()
                    while data:
                        try:q,end=decoder.raw_decode(data)
                        except json.JSONDecodeError:break
                        data=data[end:];cmd=q["msg_id"];r={"msg_id":cmd,"rval":0}
                        if cmd==257:r["param"]=42
                        elif cmd==3:r["param"]=[{"app_status":"record" if mode=="busy" else "idle"}]
                        elif cmd==1283:
                            cwd=q["param"]
                            assert cwd.startswith("/var/www/DCIM"),q
                            r["pwd"]="/tmp/fuse_d" if mode=="wrong-dir" else cwd
                        elif cmd==1282:
                            r["listing"]=([{k+"/":"0 bytes|date"} for k in files] if cwd.endswith("/DCIM") else
                                [{k:"1024 bytes|date"} for k in sorted(files[cwd.split("/")[-1]])[:50]])
                        elif cmd==1281:
                            name=q["param"];folder=cwd.split("/")[-1]
                            assert name in files[folder] and name.lower().endswith((".jpg",".mp4")),q
                            writes.append((folder,name))
                            if mode=="reject":r["rval"]=-21
                            elif mode!="ignored":files[folder].remove(name)
                        elif cmd!=258:raise AssertionError(q)
                        c.sendall(json.dumps(r).encode())
                        if cmd==258:return
        except Exception as e:errors.append(e)
        finally:s.close()
    port=s.getsockname()[1];t=threading.Thread(target=serve,daemon=True);t.start()
    r=subprocess.run(["java","-cp",CP,"cz.actioncam.YiDeleteProbe",mode,str(port)],cwd=ROOT,text=True,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,timeout=30)
    t.join(3);assert not errors,errors
    if mode=="all":assert r.returncode==0 and len(writes)==63 and files=={"105MEDIA":set(),"106MEDIA":{"notes.txt"}},r.stdout
    elif mode=="selected":assert r.returncode==0 and writes==[("105MEDIA","YDXJ0001.jpg")] and len(files["105MEDIA"])==61,r.stdout
    elif mode=="ignored":assert r.returncode!=0 and len(writes)==51 and len(set(writes))==51 and files==original,r.stdout
    elif mode in ("cancel","reject"):assert r.returncode!=0 and len(writes)==1,r.stdout
    else:assert r.returncode!=0 and not writes and files==original,(mode,r.stdout,writes)
    print("PASS Yi delete",mode)

if __name__=="__main__":
    for mode in ("selected","all","stale","duplicate","busy","wrong-dir","ignored","reject","cancel"):check(mode)
    print("9/9 Yi deletion scenarios passed")
