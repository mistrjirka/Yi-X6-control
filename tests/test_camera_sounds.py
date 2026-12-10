"""Verify that sound control writes only the beeper and requires camera readback."""
import json
import socket
import subprocess
import threading
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
CP = "build/cli:tools/json-20240303.jar"


def exercise(scenario):
    listener = socket.socket()
    listener.bind(("127.0.0.1", 0))
    listener.listen(1)
    listener.settimeout(10)
    port = listener.getsockname()[1]
    settings = {
        "buzzer_volume": "high", "system_mode": "capture",
        "capture_mode": "precise quality cont.", "app_status": "idle",
        "precise_cont_capturing": "off", "auto_power_off": "off", "photo_size": "8M"
    }
    if scenario == "missing":
        del settings["buzzer_volume"]
    if scenario == "active":
        settings.update(app_status="recording", precise_cont_capturing="on")
    before = dict(settings)
    commands, errors = [], []

    def serve():
        try:
            with listener, listener.accept()[0] as connection:
                connection.settimeout(10)
                decoder, buffer = json.JSONDecoder(), ""
                while True:
                    data = connection.recv(4096)
                    if not data:
                        return
                    buffer += data.decode()
                    while buffer:
                        try:
                            request, end = decoder.raw_decode(buffer)
                        except json.JSONDecodeError:
                            break
                        buffer = buffer[end:]
                        commands.append(request)
                        cmd = request["msg_id"]
                        reply = {"msg_id": cmd, "rval": 0}
                        if cmd == 257:
                            reply["param"] = 42
                        elif cmd == 258:
                            connection.sendall(json.dumps(reply).encode())
                            return
                        elif cmd == 3:
                            if "param" in request:
                                assert scenario == "legacy" and request["param"] == "buzzer_volume"
                                reply["param"] = [{"buzzer_volume": "settable:high#low#mute"}]
                            else:
                                reply["param"] = [{key: value} for key, value in settings.items()]
                        elif cmd == 9:
                            assert request["param"] in settings
                            if request["param"] != "buzzer_volume":
                                reply.update(permission="readonly", options=[settings[request["param"]]])
                            elif scenario == "legacy":
                                reply["rval"] = -7
                            else:
                                reply["permission"] = "readonly" if scenario == "readonly" else "settable"
                                reply["options"] = ["high", "low"] if scenario == "no-mute" else ["high", "low", "mute"]
                        elif cmd == 2:
                            assert request["type"] == "buzzer_volume", request
                            assert request["param"] == "mute", request
                            if scenario == "reject":
                                reply["rval"] = -14
                            elif scenario != "ignored":
                                settings["buzzer_volume"] = "mute"
                        else:
                            raise AssertionError(("Unexpected camera command", request))
                        connection.sendall(json.dumps(reply, separators=(",", ":")).encode())
        except Exception as error:
            errors.append(error)

    thread = threading.Thread(target=serve, daemon=True)
    thread.start()
    result = subprocess.run(
        ["java", "-cp", CP, "cz.actioncam.CameraSoundsProbe", str(port), scenario],
        cwd=ROOT, text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=30
    )
    thread.join(3)
    assert result.returncode == 0, (scenario, result.stdout)
    assert not errors, (scenario, errors)
    # The complete sound runner must never depend on SD reads or program-file inspection.
    assert all(request["msg_id"] in (257, 258, 3, 9, 2) for request in commands), commands
    assert all(request["param"] == "buzzer_volume" for request in commands if request["msg_id"] == 9), commands
    writes = [request for request in commands if request["msg_id"] == 2]
    expected_writes = scenario in ("modern", "legacy", "active", "reject", "ignored")
    assert len(writes) == int(expected_writes), (scenario, writes)
    for key, value in before.items():
        if key != "buzzer_volume":
            assert settings[key] == value, (scenario, key)
    if scenario == "active":
        assert settings["precise_cont_capturing"] == "on"
    print("PASS camera sounds " + scenario)


if __name__ == "__main__":
    scenarios = ("read", "modern", "legacy", "active", "readonly", "no-mute", "missing", "unadvertised", "reject", "ignored")
    for case in scenarios:
        exercise(case)
    print(f"{len(scenarios)}/{len(scenarios)} camera-sound protocol cases passed")
