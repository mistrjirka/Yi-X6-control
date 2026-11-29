"""Protocol inventory and HTTP media transfer tests, no Android device needed."""
import json
import socket
import subprocess
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

ROOT=Path(__file__).resolve().parents[1]
CP="build/cli:tools/json-20240303.jar"
DATA=b"camera photo sample"

def probe(*args):
    return subprocess.run(["java","-cp",CP,"cz.actioncam.MediaProbe",*map(str,args)],
                          cwd=ROOT,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True,timeout=18)

def mock_list(folder):
    sock=socket.socket()
    sock.bind(("127.0.0.1",0));sock.listen()
    port=sock.getsockname()[1]
    commands=[]
    error=[]
    def serve():
        try:
            sock.settimeout(10)
            c,_=sock.accept()
            with c:
                c.settimeout(10);data="";cwd=""
                while True:
                    b=c.recv(4096)
                    if not b:break
                    data+=b.decode()
                    while data:
                        try:q,end=json.JSONDecoder().raw_decode(data)
                        except json.JSONDecodeError:break
                        data=data[end:];ident=q["msg_id"];commands.append(ident)
                        r={"msg_id":ident,"rval":0}
                        if ident==257:r["param"]=23
                        elif ident==1283:cwd=q["param"];r["pwd"]=cwd
                        elif ident==1282:
                            if cwd.endswith("/DCIM"):
                                r["listing"]=[{"105MEDIA/":"0 bytes|date"},{"106MEDIA/":"0 bytes|date"},{"../":"0 bytes|date"},{"OTHER/":"0 bytes|date"},{"105MEDIA/":"0 bytes|date"}]
                            else:
                                r["listing"]=[{"YDXJ0002.MP4":"400 bytes|2017-01-01"},{"YDXJ0001.jpg":"19 bytes|2017-01-01"},{"YDXJ0001.jpg":"19 bytes|2017-01-01"},{"../evil.jpg":"3 bytes|date"},{"extra.txt":"3 bytes|date"},{"bad..jpg":"3 bytes|date"},{"YDXJ0000.JPG":"unknown"}]
                        elif ident!=258:raise AssertionError(q)
                        c.sendall(json.dumps(r).encode())
                        if ident==258:return
        except Exception as e:error.append(e)
        finally:sock.close()
    thread=threading.Thread(target=serve,daemon=True);thread.start()
    result=probe("list",port,folder);thread.join(2)
    assert not error,error
    if folder=="":assert result.returncode==0 and result.stdout.splitlines()==["106MEDIA|-1|null|date","105MEDIA|-1|null|date"],result.stdout
    elif folder=="105MEDIA":
        assert result.returncode==0,result.stdout
        assert result.stdout.splitlines()==["105MEDIA/YDXJ0002.MP4|400|video/mp4|2017-01-01","105MEDIA/YDXJ0001.jpg|19|image/jpeg|2017-01-01","105MEDIA/YDXJ0000.JPG|-1|image/jpeg|"],result.stdout
    else:assert result.returncode!=0 and commands==[257],(commands,result.stdout)
    print("PASS list "+repr(folder))

class Handler(BaseHTTPRequestHandler):
    def log_message(self,*args):pass
    def do_GET(self):
        if self.path=="/redirect":
            self.send_response(302);self.send_header("Location","/good");self.end_headers();return
        if self.path=="/missing":
            self.send_response(404);self.end_headers();return
        self.send_response(200)
        self.send_header("Content-Type","text/html" if self.path=="/html" else "image/jpeg")
        if self.path=="/badlength":self.send_header("Content-Length",str(len(DATA)+1))
        elif self.path!="/oversized":self.send_header("Content-Length",str(len(DATA)))
        self.end_headers()
        try:
            self.wfile.write(DATA[:-3] if self.path=="/truncated" else DATA+b"x" if self.path=="/oversized" else DATA)
        except OSError:pass

def main():
    for folder in ("","105MEDIA","../outside"):mock_list(folder)
    result=probe("url")
    assert result.returncode==0 and "http://192.168.42.1:80/DCIM/105MEDIA/YDXJ%20001.jpg" in result.stdout,result.stdout
    print("PASS safe URL generation")
    server=ThreadingHTTPServer(("127.0.0.1",0),Handler)
    threading.Thread(target=server.serve_forever,daemon=True).start()
    try:
        cases=[("copy","good",None),("copy","badlength","size changed"),
               ("copy","truncated","Incomplete transfer"),("copy","oversized","more bytes"),
               ("copy","redirect","HTTP status 302"),("copy","html","error page"),
               ("copy","missing","HTTP status 404"),("cancel","good","Transfer cancelled")]
        for mode,path,error in cases:
            r=probe(mode,f"http://127.0.0.1:{server.server_port}/{path}")
            if error:assert r.returncode!=0 and error in r.stdout,(mode,path,r.stdout)
            else:assert r.returncode==0 and "Copied 19 bytes exactly" in r.stdout,r.stdout
            print(f"PASS {mode}/{path}")
    finally:server.shutdown();server.server_close()
    print("12/12 file scenarios passed")

if __name__=="__main__":main()
