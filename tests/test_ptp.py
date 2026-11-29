"""Read-only PTP/IP loopback handshake and transaction validation."""
import socket
import struct
import threading
import subprocess
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
CP="build/cli:tools/json-20240303.jar"
def packet(t,data=b""):return struct.pack("<II",len(data)+8,t)+data
def exact(s,n):
    buf=b""
    while len(buf)<n:
        part=s.recv(n-len(buf))
        if not part:raise EOFError()
        buf+=part
    return buf
def receive(s):
    n,t=struct.unpack("<II",exact(s,8))
    return t,exact(s,n-8)
def ptpstr(s):
    b=s.encode("utf-16-le")+b"\x00\x00"
    return bytes([len(b)//2])+b
def array16(*v):return struct.pack("<I",len(v))+struct.pack("<"+"H"*len(v),*v)
def fixture():
    return (struct.pack("<HIH",100,0,100)+ptpstr("iCatch")+struct.pack("<H",0)+
        array16(0x1001,0x1004,0x1005,0x1015)+array16()+array16(0x5001)+array16()+array16()+
        ptpstr("Mock")+ptpstr("Mock X6")+ptpstr("1.0")+ptpstr("000"))
def test(mode):
    listener=socket.socket();listener.bind(("127.0.0.1",0));listener.listen(2);listener.settimeout(10)
    errors=[];operations=[]
    def server():
        try:
            with listener,listener.accept()[0] as c:
                c.settimeout(10)
                t,raw=receive(c);assert t==1 and "localhost".encode("utf-16-le") in raw
                c.sendall(packet(2,struct.pack("<I",42)))
                with listener.accept()[0] as ev:
                    t,raw=receive(ev);assert t==3 and raw==struct.pack("<I",42)
                    ev.sendall(packet(4))
                    while True:
                        t,raw=receive(c);assert t==6
                        phase,opcode,tx=struct.unpack_from("<IHI",raw)
                        operations.append(opcode);data=None
                        if opcode==0x1001:data=fixture()
                        elif opcode==0x1004:data=struct.pack("<II",1,0x50001)
                        elif opcode==0x1005:data=struct.pack("<HHHQQ",4,2,0,32000000000,30000000000)
                        elif opcode==0x1015:data=b"\x5a"
                        elif opcode not in (0x1002,0x1003):raise AssertionError(hex(opcode))
                        if data is not None:
                            c.sendall(packet(9,struct.pack("<IQ",tx,len(data))))
                            c.sendall(packet(12,struct.pack("<I",tx+(1 if mode=="bad" else 0))+data))
                            if mode=="bad":return
                        c.sendall(packet(7,struct.pack("<HI",0x2001,tx)))
                        if opcode==0x1003:return
        except Exception as e:errors.append(e)
    t=threading.Thread(target=server,daemon=True);t.start()
    r=subprocess.run(["java","-cp",CP,"cz.actioncam.PtpReadProbe",str(listener.getsockname()[1]),mode],
                     cwd=ROOT,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True,timeout=25)
    t.join(3)
    assert r.returncode==0,(mode,r.stdout)
    assert not errors,errors
    assert 0x1016 not in operations
    if mode=="ok":assert operations==[0x1002,0x1001,0x1004,0x1005,0x1015,0x1003],operations
    print("PASS PTP/IP",mode)
test("ok");test("bad")
print("2/2 read-only PTP/IP cases passed")
