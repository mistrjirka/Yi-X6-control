"""Strict, original PTP/IP fixtures. No vendor SDK or device binaries used."""
import socket
import struct
import threading
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
CP = "build/cli:tools/json-20240303.jar"
MODE, INTERVAL, DURATION, SIZE = 0xD604, 0x501B, 0x501A, 0x5003
JPEG = b"\xff\xd8mock photo\xff\xd9"
THUMB = b"\xff\xd8\xff\xd9"
OPS = [0x1001, 0x1002, 0x1003, 0x1004, 0x1005, 0x1007, 0x1008, 0x1009, 0x100A,
       0x100E, 0x1014, 0x1015, 0x1016]


def packet(t, data=b""):
    return struct.pack("<II", 8+len(data), t)+data


def exact(s, n):
    out = bytearray()
    while len(out) < n:
        part = s.recv(n-len(out))
        if not part:
            raise EOFError("socket closed")
        out.extend(part)
    return bytes(out)


def receive(s):
    length, t = struct.unpack("<II", exact(s, 8))
    return t, exact(s, length-8)


def string(s):
    b = s.encode("utf-16-le")+b"\x00\x00"
    return bytes([len(b)//2])+b


def array(values, width):
    return struct.pack("<I", len(values))+struct.pack("<"+width*len(values), *values)


def device_info():
    return (struct.pack("<HIH", 100, 0, 100)+string("test")+struct.pack("<H", 0)
            +array(OPS, "H")+array([], "H")+array([MODE, INTERVAL, DURATION, SIZE], "H")
            +array([0x3801], "H")+array([0x3801], "H")
            +string("Mock")+string("X6 fixture")+string("1.0")+string("123"))


def encode(t, value):
    if t == 0xffff:
        return string(value)
    return struct.pack("<"+{2:"B",4:"H",6:"I"}[t], value)


def object_info():
    fixed = bytearray(52)
    struct.pack_into("<IHHI", fixed, 0, 0x50001, 0x3801, 0, len(JPEG))
    # Intentionally repeated filename, as can happen across DCF folders.
    return bytes(fixed)+string("IMG_0001.JPG")+string("20261129T120000")+string("")+string("")


def exercise(scenario):
    listener=socket.socket()
    listener.bind(("127.0.0.1", 0)); listener.listen(2); listener.settimeout(12)
    props={MODE:3, INTERVAL:5, DURATION:10, SIZE:"2560x1920"}
    if scenario in ("busy","sample-busy"): props[MODE]=7
    choices={MODE:[1,3,7,9], INTERVAL:[2,3,5,10,20,30,60],
             DURATION:[10,30,65535], SIZE:["2560x1920","4000x3000"]}
    if scenario=="unsupported": choices[DURATION]=[10,30]
    types={MODE:4, INTERVAL:6, DURATION:4, SIZE:0xffff}
    handles=[1,2]
    writes=[]
    commands=[]
    errors=[]

    def serve():
        try:
            with listener, listener.accept()[0] as c:
                c.settimeout(15)
                t,raw=receive(c)
                assert t==1 and "localhost".encode("utf-16-le") in raw
                c.sendall(packet(2,struct.pack("<I",42)))
                with listener.accept()[0] as event:
                    t,raw=receive(event)
                    assert t==3 and raw==struct.pack("<I",42)
                    event.sendall(packet(4))
                    while True:
                        t,raw=receive(c); assert t==6
                        phase,op,tx=struct.unpack_from("<IHI",raw)
                        args=struct.unpack_from("<"+"I"*((len(raw)-10)//4),raw,10)
                        commands.append(op)
                        data=None
                        if op==0x1001:data=device_info()
                        elif op==0x1004:data=array([0x50001],"I")
                        elif op==0x1005:data=struct.pack("<HHHQQ",4,2,0,32000000000,0 if scenario=="empty" else 30000000000)
                        elif op==0x1014:
                            code=args[0]; typ=types[code]
                            data=(struct.pack("<HHB",code,typ,1)
                                  +encode(typ,choices[code][0])+encode(typ,props[code])+b"\x02"
                                  +struct.pack("<H",len(choices[code]))
                                  +b"".join(encode(typ,v) for v in choices[code]))
                        elif op==0x1015:data=encode(types[args[0]],props[args[0]])
                        elif op==0x1016:
                            assert phase==2
                            code=args[0]
                            kind,start=receive(c);assert kind==9
                            t_id,size=struct.unpack("<IQ",start);assert t_id==tx
                            kind,end=receive(c);assert kind==12 and struct.unpack_from("<I",end)[0]==tx
                            value_bytes=end[4:];assert len(value_bytes)==size
                            value=next(v for v in choices[code] if encode(types[code],v)==value_bytes)
                            writes.append((code,value))
                            if scenario=="ignored" and code==INTERVAL:
                                pass
                            else:props[code]=value
                        elif op==0x1007:data=array(handles,"I")
                        elif op==0x1008:
                            assert args[0] in handles;data=object_info()
                        elif op==0x1009:data=JPEG
                        elif op==0x100A:data=THUMB
                        elif op==0x100E:
                            if scenario!="no-photo":handles.append(3)
                        elif op not in (0x1002,0x1003):raise AssertionError(hex(op))
                        if data is not None:
                            c.sendall(packet(9,struct.pack("<IQ",tx,len(data))))
                            mid=len(data)//2
                            c.sendall(packet(10,struct.pack("<I",tx)+data[:mid]))
                            c.sendall(packet(12,struct.pack("<I",tx)+data[mid:]))
                        c.sendall(packet(7,struct.pack("<HI",0x2001,tx)))
                        if op==0x1003:return
        except Exception as e:errors.append(e)

    thread=threading.Thread(target=serve,daemon=True);thread.start()
    result=subprocess.run(["java","-cp",CP,"cz.actioncam.LamaxProtocolProbe",str(listener.getsockname()[1]),scenario],
                          cwd=ROOT,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True,timeout=30)
    thread.join(3)
    assert result.returncode==0,(scenario,result.stdout)
    assert not errors,(scenario,errors)
    if scenario=="start":
        assert writes==[(MODE,9),(SIZE,"4000x3000"),(INTERVAL,20),(DURATION,65535),(MODE,7),(MODE,9)],writes
        assert commands.count(0x100E)==0,"phone-driven repeated shutter"
    elif scenario in ("unsupported","busy","empty","catalog","sample-busy","sample-unsupported"):
        assert not writes,(scenario,writes)
    elif scenario=="ignored":
        assert (MODE,7) not in writes,writes
    if scenario in ("single","no-photo","sample"):assert commands.count(0x100E)==1
    if scenario=="sample":
        assert writes==[(SIZE,"4000x3000"),(SIZE,"2560x1920")],writes
    if scenario in ("sample-busy","sample-unsupported"):assert commands.count(0x100E)==0
    print(result.stdout.strip())


if __name__=="__main__":
    for scenario in ("start","unsupported","busy","ignored","empty","single","no-photo","catalog","sample","sample-busy","sample-unsupported"):
        exercise(scenario)
    print("11/11 Lamax protocol cases passed")
