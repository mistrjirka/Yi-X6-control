"""Execute the actual generated POSIX helper in an isolated fake-camera SD root.

The RTOS interpreter and Linux/RTOS bridge cannot be certified by this test.
"""
import datetime
import os
from pathlib import Path
import subprocess
import tempfile

ROOT=Path(__file__).resolve().parents[1]
CP="build/cli:tools/json-20240303.jar"
UTC=datetime.timezone.utc

class Camera:
    def __init__(self,tmp,pattern="day"):
        self.root=Path(tmp)/"sd";self.root.mkdir()
        (self.root/"DCIM").mkdir()
        self.ram=Path(tmp)/"ram";self.ram.mkdir()
        self.bin=Path(tmp)/"bin";self.bin.mkdir()
        subprocess.run(["java","-cp",CP,"cz.actioncam.DailyScheduleProbe",str(self.root),pattern],
                       cwd=ROOT,check=True,stdout=subprocess.DEVNULL)
        helper,base,nxt,clock,status=(self.root/"names.txt").read_text().splitlines()
        self.base=self.root/base;self.next=self.root/nxt;self.clock=self.root/clock;self.status=self.root/status
        self.script=self.root/helper
        s=self.script.read_text().replace("/tmp/fuse_d",str(self.root)).replace("/tmp/ac",str(self.ram/"ac"))
        s=s.replace("/proc/uptime",str(self.ram/"uptime"))
        self.script.write_text(s)
        subprocess.run(["sh","-n",str(self.script)],check=True)
        for name,contents in {
            "date":'#!/bin/sh\ncat "$AC_DATE"\n',
            "touch":'#!/bin/sh\nexec /usr/bin/touch -d "@$AC_EPOCH" "$@"\n',
        }.items():
            f=self.bin/name;f.write_text(contents);f.chmod(0o755)
        self.env=dict(os.environ,PATH=str(self.bin)+":"+os.environ["PATH"],AC_DATE=str(self.ram/"date"))
        self.epoch=0

    def now(self,value,uptime,invalid=False):
        dt=datetime.datetime.fromisoformat(value).replace(tzinfo=UTC)
        self.epoch=int(dt.timestamp())
        (self.ram/"date").write_text("bad date\n" if invalid else dt.strftime("%Y%m%d %H%M%S ")+str(self.epoch)+"\n")
        (self.ram/"uptime").write_text(str(uptime)+".0 0.0\n")
        self.env["AC_EPOCH"]=str(self.epoch)

    def check(self,wanted):
        # The boot interpreter restores the baseline before calling the helper.
        self.next.write_bytes(self.base.read_bytes())
        subprocess.run(["sh",str(self.script)],env=self.env,check=True,timeout=10)
        value=self.status.read_text().strip()
        assert value==wanted,(value,wanted,self.script.read_text())
        assert (self.next.read_bytes()==self.base.read_bytes())==(wanted!="outside-window"),value

def test(name,fn,pattern="day"):
    with tempfile.TemporaryDirectory(prefix="daily-test-") as tmp:
        fn(Camera(tmp,pattern))
    print("PASS daily "+name)

def active(c):
    c.now("2026-11-29T12:00:00",10);c.check("scheduled-capture")
    assert c.clock.read_text().startswith("20261129 120000")

def outside(c):
    c.now("2026-11-29T19:00:00",10);c.check("outside-window")

def reset(c):
    c.now("2008-01-01T12:00:00",10);c.check("fallback:before-installation")
    assert not c.clock.exists()

def invalid(c):
    c.now("2026-11-29T12:00:00",10,invalid=True);c.check("fallback:date-read")

def future_photo(c):
    c.now("2026-11-29T12:00:00",10)
    photo=c.root/"DCIM"/"newer.JPG";photo.write_bytes(b"jpeg")
    os.utime(photo,(c.epoch+600,c.epoch+600))
    c.check("fallback:before-latest-photo")
    assert not c.clock.exists()

def rollback(c):
    c.now("2026-11-29T20:00:00",10);c.check("outside-window")
    checkpoint=c.clock.read_bytes()
    # Simulate reboot: volatile data lost, persistent checkpoint remains.
    for f in c.ram.glob("ac*"):f.unlink()
    c.now("2026-11-29T19:00:00",10);c.check("fallback:before-checkpoint")
    assert c.clock.read_bytes()==checkpoint

def stalled(c):
    c.now("2026-11-29T20:00:00",10);c.check("outside-window")
    c.now("2026-11-29T20:00:00",22);c.check("fallback:clock-jump-or-stall")
    c.now("2026-11-29T20:00:12",34);c.check("outside-window")

def corrupt(c):
    c.clock.write_text("invalid checkpoint\n")
    c.now("2026-11-29T20:00:00",10);c.check("fallback:invalid-checkpoint")

def overnight(c):
    c.now("2026-11-30T00:00:00",10);c.check("scheduled-capture")
    c.now("2026-11-30T06:00:00",21610);c.check("outside-window")

if __name__=="__main__":
    for name,fn in [("active",active),("outside",outside),("reset",reset),("invalid",invalid),
                    ("future-photo",future_photo),("rollback",rollback),("stalled-recovery",stalled),("corrupt",corrupt)]:
        test(name,fn)
    test("overnight",overnight,"night")
    print("9/9 generated daily shell scenarios passed")
