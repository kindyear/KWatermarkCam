"""Forward the iOS XCTest mailbox to one local test server, never a production host."""
import argparse
import base64
import http.client
import json
from pathlib import Path
import subprocess
import tempfile
import time
import uuid


def transfer(device, direction, source, destination):
    return subprocess.run(
        ["xcrun", "devicectl", "device", "copy", direction, "--device", device,
         "--domain-type", "appDataContainer", "--domain-identifier", "cn.kindyear.kwatermarkcam.ios",
         "--source", str(source), "--destination", str(destination), "--timeout", "10"],
        stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, check=False,
    ).returncode == 0


def exchange(port, request):
    route = request["path"]
    if not route.startswith("/api/") or request["method"] not in ("GET", "POST"):
        raise ValueError("Expected a fixture API request")
    headers = {k: v for k, v in request["headers"].items()
               if k.lower() in ("authorization", "content-type")}
    client = http.client.HTTPConnection("127.0.0.1", port, timeout=30)
    try:
        client.request(request["method"], route, base64.b64decode(request["body"], validate=True), headers)
        response = client.getresponse()
        print(request["method"], response.status, flush=True)
        return dict(id=request["id"], status=response.status, headers=dict(response.getheaders()),
                    body=base64.b64encode(response.read()).decode("ascii"))
    finally:
        client.close()


def run(device, port, directory):
    request_file = directory / "request"
    response_file = directory / "response"
    previous = None
    submitted = False
    deadline = time.monotonic() + 240
    while time.monotonic() < deadline:
        time.sleep(0.3)
        request_file.unlink(missing_ok=True)
        if not transfer(device, "from", "Documents/kw-request.json", request_file):
            continue
        request = json.loads(request_file.read_bytes())
        identifier = uuid.UUID(request["id"])
        if identifier != previous:
            response_file.write_text(json.dumps(exchange(port, request)))
            previous, submitted = identifier, False
        if not submitted:
            # The phone may consume a reply before devicectl checks the destination.
            # Only resend cached bytes, never repeat a reservation or an upload.
            submitted = transfer(device, "to", response_file, "Documents/kw-response.json")
        if request["path"] == "/api/client/unbind" and submitted:
            return
    raise TimeoutError("Check the XCTest result and device connection")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("device")
    parser.add_argument("port", type=int)
    args = parser.parse_args()
    with tempfile.TemporaryDirectory() as workspace:
        run(args.device, args.port, Path(workspace))
