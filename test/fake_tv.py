"""CastTest 용 가짜 크롬캐스트. 사용: python3 fake_tv.py PORT cert.pem key.pem"""
import socket, ssl, struct, sys, time

def vi(n):
    o = b''
    while n > 127: o += bytes([n & 127 | 128]); n >>= 7
    return o + bytes([n])
def enc(ns, body):
    f = lambda k, s: bytes([k << 3 | 2]) + vi(len(s.encode())) + s.encode()
    m = b'\x08\x00' + f(2, 'receiver-0') + f(3, '*') + f(4, ns) + b'\x28\x00' + f(6, body)
    return struct.pack('>I', len(m)) + m
c = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER); c.load_cert_chain(sys.argv[2], sys.argv[3])
l = socket.create_server(('127.0.0.1', int(sys.argv[1]))); print('up', flush=True)
s = c.wrap_socket(l.accept()[0], server_side=True); s.settimeout(10)
def rd(n):
    b = b''
    while len(b) < n:
        x = s.recv(n - len(b))
        if not x: raise EOFError
        b += x
    return b
s.sendall(enc('urn:x-cast:com.google.cast.tp.heartbeat', '{"type":"PING"}'))
got = []
while len(got) < 2:  # PONG 과 LAUNCH 는 순서가 바뀔 수 있다
    got.append(rd(struct.unpack('>I', rd(4))[0]))
all_ = b''.join(got)
ok = b'PONG' in all_ and b'LAUNCH' in all_ and b'receiver-0' in all_
s.sendall(enc('urn:x-cast:com.google.cast.receiver', '{"type":"RECEIVER_STATUS","t":"거실 %s"}' % ('ok' if ok else 'bad')))
time.sleep(.3); s.close()
