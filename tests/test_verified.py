import subprocess
from test_core import Camera, ROOT, CP

def test(action,mode):
    camera=Camera(mode)
    r=subprocess.run(["java","-cp",CP,"cz.actioncam.VerifiedProbe",action,str(camera.port)],
                     cwd=ROOT,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True,timeout=18)
    camera.thread.join(3)
    if camera.err:raise camera.err
    assert r.returncode==0,r.stdout
    assert camera.commands.count(257)==1,camera.commands
    assert camera.commands.count(258)==1,camera.commands
    if action in ("probe","preview","unclaimed"):
        assert camera.commands.count(3)==1,camera.commands
    if action=="capture":
        assert camera.frames==1,camera.commands
    if action=="preview":
        assert camera.commands.count(259)==1 and camera.commands.count(260)==1,camera.commands
    if action=="format":
        assert camera.commands.count(4)==1,camera.commands
    print("PASS single authenticated session",action,camera.commands)

if __name__=="__main__":
    r=subprocess.run(["java","-cp",CP,"cz.actioncam.VerifiedProbe","identity"],cwd=ROOT,check=True)
    for action,mode in [("probe","normal"),("preview","normal"),("capture","normal"),("format","needs-format"),("unclaimed","normal")]:
        test(action,mode)
    print("6/6 verified session cases passed")
