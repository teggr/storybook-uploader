#!/usr/bin/env python3
import json
import os
import pwd
import socket
import struct
import sys

ADDRESS = "\0orca-workspace-credentials"
MAX_MESSAGE = 65536


def read_message(stream):
    line = stream.readline(MAX_MESSAGE + 1)
    if not line or len(line) > MAX_MESSAGE or not line.endswith(b"\n"):
        raise ValueError("invalid credential broker message")
    return json.loads(line)


def request(message):
    with socket.socket(socket.AF_UNIX, socket.SOCK_STREAM) as client:
        client.settimeout(10)
        client.connect(ADDRESS)
        with client.makefile("rwb") as stream:
            stream.write(json.dumps(message).encode() + b"\n")
            stream.flush()
            response = read_message(stream)
    if "error" in response:
        raise RuntimeError(response["error"])
    return response


def serve():
    credentials = None
    orca_uid = pwd.getpwnam("orca").pw_uid
    with socket.socket(socket.AF_UNIX, socket.SOCK_STREAM) as server:
        server.bind(ADDRESS)
        server.listen()
        while True:
            conn, _ = server.accept()
            with conn:
                conn.settimeout(10)
                try:
                    _, uid, _ = struct.unpack("3i", conn.getsockopt(socket.SOL_SOCKET, socket.SO_PEERCRED, 12))
                    with conn.makefile("rwb") as stream:
                        message = read_message(stream)
                        action = message.get("action")
                        if action == "ping" and uid == 0:
                            response = {"ok": True}
                        elif action == "set" and uid == 0 and credentials is None:
                            values = message.get("credentials")
                            if not isinstance(values, dict) or set(values) != {"GH_TOKEN", "COPILOT_GITHUB_TOKEN"} or not all(isinstance(value, str) for value in values.values()) or not values["GH_TOKEN"]:
                                response = {"error": "invalid credentials"}
                            else:
                                credentials = values
                                response = {"ok": True}
                        elif action == "get" and uid in (0, orca_uid) and credentials is not None:
                            response = {"credentials": credentials}
                        else:
                            response = {"error": "credential request denied"}
                        stream.write(json.dumps(response).encode() + b"\n")
                        stream.flush()
                except (OSError, ValueError, AttributeError) as error:
                    print(f"credential broker: {type(error).__name__}", file=sys.stderr)


def main():
    name = os.path.basename(sys.argv[0])
    if name in ("gh", "copilot"):
        credentials = request({"action": "get"})["credentials"]
        env = os.environ.copy()
        env.update({key: value for key, value in credentials.items() if value})
        executable = "/usr/bin/gh" if name == "gh" else "/usr/local/lib/node_modules/@github/copilot/npm-loader.js"
        os.execve(executable, [name, *sys.argv[1:]], env)
    elif len(sys.argv) == 2 and sys.argv[1] == "serve":
        serve()
    elif len(sys.argv) == 2 and sys.argv[1] == "ping":
        request({"action": "ping"})
    elif len(sys.argv) == 2 and sys.argv[1] == "set":
        credentials = json.load(sys.stdin)
        request({"action": "set", "credentials": credentials})
    else:
        raise ValueError("invalid credential broker command")


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, KeyError, RuntimeError) as error:
        print(f"credential broker: {error}", file=sys.stderr)
        sys.exit(1)
