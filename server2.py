#!/usr/bin/env python3
"""
server_udp_secure_frag.py
Secure UDP server with AES-GCM + simple fragmentation/reassembly and acknowledgements.

Packet format (from sender->server):
[HEADER (12 bytes)] + [payload bytes]
HEADER:
  msg_id: 8 bytes unsigned big-endian
  total: 2 bytes unsigned big-endian (number of fragments)
  seq:   2 bytes unsigned big-endian (fragment index, 0..total-1)

Payload:
  Base64-encoded bytes of (nonce || ciphertext) produced by AESGCM.encrypt(...)

Server collects fragments until all 'total' are present, reassembles the base64 stream,
decodes, decrypts and processes the command. The server then constructs a reply (bytes),
encrypts it, base64-encodes it, fragments it similarly and sends reply fragments to client.

A simple ACK message "ACK_ALL_<msg_id>" is sent to the client after a full request is assembled
to let the client stop retransmitting. Client side also expects server reply fragments.

Note: This is a lightweight reliability layer — for production use DTLS or full reassembly protocols.
"""

import socket
import os
import base64
import struct
import time
import threading
import traceback
import hashlib
from collections import defaultdict

from cryptography.hazmat.primitives.ciphers.aead import AESGCM
import matplotlib.pyplot as plt
import pandas as pd
import numpy as np

# --- CONFIG ---
BIND_HOST = "127.0.0.1"
BIND_PORT = 12345
PASSPHRASE = b"super-secret-change"   # change to your secret (same as client)
KEY = hashlib.sha256(PASSPHRASE).digest()
AES_NONCE_SIZE = 12
CHUNK_PAYLOAD_SIZE = 4000   # size of base64 chunk payload per UDP packet (safe)
MAX_UDP = 65507
FRAGMENT_HEADER_FMT = "!QHH"  # msg_id (8 bytes), total (2 bytes), seq (2 bytes)
FRAGMENT_HEADER_SIZE = struct.calcsize(FRAGMENT_HEADER_FMT)
FRAG_TIMEOUT = 30.0  # seconds to wait before discarding partial message
CLEANUP_INTERVAL = 10.0
# ----------------

aesgcm = AESGCM(KEY)

sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
sock.bind((BIND_HOST, BIND_PORT))
sock.settimeout(1.0)
print(f"[server] Listening on {BIND_HOST}:{BIND_PORT}")

# store incoming fragments: msg_id -> { 'addr': (ip,port), 'total': int, 'frags': dict(seq->bytes), 'last': time }
incoming = {}
incoming_lock = threading.Lock()

def encrypt_bytes(plaintext: bytes) -> bytes:
    nonce = os.urandom(AES_NONCE_SIZE)
    ct = aesgcm.encrypt(nonce, plaintext, associated_data=None)
    return base64.b64encode(nonce + ct)

def decrypt_b64payload(b64payload: bytes) -> bytes:
    raw = base64.b64decode(b64payload)
    if len(raw) < AES_NONCE_SIZE:
        raise ValueError("ciphertext too short")
    nonce = raw[:AES_NONCE_SIZE]
    ct = raw[AES_NONCE_SIZE:]
    return aesgcm.decrypt(nonce, ct, associated_data=None)

def send_fragmented(addr, payload_bytes: bytes, sock):
    """
    payload_bytes: already base64-encoded bytes (e.g., the output of encrypt_bytes)
    Fragment into chunks, add header, and send.
    """
    # split into CHUNK_PAYLOAD_SIZE chunks
    total = (len(payload_bytes) + CHUNK_PAYLOAD_SIZE - 1) // CHUNK_PAYLOAD_SIZE
    # choose a msg_id for reply
    msg_id = int.from_bytes(os.urandom(8), 'big')
    for seq in range(total):
        start = seq * CHUNK_PAYLOAD_SIZE
        end = start + CHUNK_PAYLOAD_SIZE
        chunk = payload_bytes[start:end]
        header = struct.pack(FRAGMENT_HEADER_FMT, msg_id, total, seq)
        packet = header + chunk
        sock.sendto(packet, addr)
    # done
    return msg_id, total

def process_command_bytes(cmd_bytes: bytes):
    """
    Mimic original server behavior: simple commands and eval/exec (with caution).
    Returns bytes response (not encrypted yet).
    """
    ns = {'np': np, 'pd': pd, 'plt': plt, 'print': print}
    cmd = cmd_bytes.decode('utf-8', errors='replace').strip()
    if cmd in ("exit()", "quit()"):
        return b"Bye"

    if cmd == "chart":
        try:
            # a demo plot: you can replace with real plotting logic from saved df in ns
            plt.figure(figsize=(6,4))
            plt.plot([1,2,3,4], [10,20,15,25])
            plt.title("Demo chart")
            plt.savefig("plot.jpg", dpi=150, bbox_inches='tight')
            plt.close()
            with open("plot.jpg","rb") as f:
                return f.read()
        except Exception as e:
            return f"ERROR plot: {e}".encode()

    if cmd.endswith(".csv"):
        try:
            df = pd.read_csv(cmd)
            ns['df'] = df
            return f"df loaded: {len(df)} rows".encode()
        except Exception as e:
            return str(e).encode()

    # try eval then exec
    try:
        r = eval(cmd, {"__builtins__": {}}, ns)
        return str(r).encode()
    except Exception:
        try:
            exec(cmd, {"__builtins__": {}}, ns)
            return b"OK"
        except Exception as e:
            return f"ERROR exec: {e}".encode()

def cleanup_incoming():
    while True:
        time.sleep(CLEANUP_INTERVAL)
        now = time.time()
        with incoming_lock:
            stale = [mid for mid, info in incoming.items() if now - info['last'] > FRAG_TIMEOUT]
            for mid in stale:
                print(f"[server] Cleaning up stale msg {mid}")
                del incoming[mid]

cleanup_thread = threading.Thread(target=cleanup_incoming, daemon=True)
cleanup_thread.start()

print("[server] Ready to receive fragments...")

try:
    while True:
        try:
            packet, addr = sock.recvfrom(MAX_UDP)
        except socket.timeout:
            continue
        except KeyboardInterrupt:
            break
        except Exception as e:
            print("recv error:", e)
            continue

        if len(packet) < FRAGMENT_HEADER_SIZE:
            print("[server] Packet too small, ignoring.")
            continue

        try:
            header = packet[:FRAGMENT_HEADER_SIZE]
            msg_id, total, seq = struct.unpack(FRAGMENT_HEADER_FMT, header)
            chunk = packet[FRAGMENT_HEADER_SIZE:]
        except Exception as e:
            print("[server] Header unpack failed:", e)
            continue

        with incoming_lock:
            info = incoming.get(msg_id)
            if info is None:
                info = {'addr': addr, 'total': total, 'frags': {}, 'last': time.time()}
                incoming[msg_id] = info
            # update (freshness)
            info['last'] = time.time()
            # store fragment (if new)
            if seq not in info['frags']:
                info['frags'][seq] = chunk

            # if we've received all fragments, reassemble
            if len(info['frags']) == info['total']:
                # reassemble
                b64payload = b''.join(info['frags'][i] for i in range(info['total']))
                # ack full receipt so client can stop retransmits
                try:
                    ack_msg = f"ACK_ALL_{msg_id}".encode('utf-8')
                    sock.sendto(ack_msg, addr)
                except Exception:
                    pass

                # remove from incoming storage to free memory
                del incoming[msg_id]

                # decrypt and process
                try:
                    plaintext = decrypt_b64payload(b64payload)
                    print(f"[server] Received full message {msg_id} from {addr}: {plaintext[:200]!r}")
                except Exception as e:
                    print("[server] Decrypt error:", e)
                    # send an encrypted error reply
                    err = f"ERROR decrypt: {e}".encode()
                    enc = encrypt_bytes(err)
                    send_fragmented(addr, enc, sock)
                    continue

                # process command
                try:
                    resp = process_command_bytes(plaintext)
                except Exception as e:
                    tb = traceback.format_exc()
                    print("[server] process error:", tb)
                    resp = f"ERROR process: {e}".encode()

                # encrypt response and fragment + send to client
                enc_resp = encrypt_bytes(resp)
                send_fragmented(addr, enc_resp, sock)

except KeyboardInterrupt:
    print("[server] Shutting down.")
finally:
    sock.close()

