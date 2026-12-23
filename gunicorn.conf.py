"""Read by gunicorn at start-up (see entrypoint.sh)."""
import socket
import struct


def when_ready(server):
    # Drop a connection that goes quiet in the middle of a request. Otherwise a few of them hold every worker
    # thread and nobody else gets in. Accepted connections inherit this from the listening socket.
    for listener in server.LISTENERS:
        listener.sock.setsockopt(socket.SOL_SOCKET, socket.SO_RCVTIMEO, struct.pack("ll", 15, 0))
