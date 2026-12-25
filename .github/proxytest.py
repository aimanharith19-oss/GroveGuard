import socket,ssl,sys,time,concurrent.futures as cf
PORT=8899; UA="Mozilla/5.0 (Linux; Android 14) Chrome/130 Mobile"
ctx=ssl.create_default_context(cafile="ca.pem"); ctx.verify_flags&=~ssl.VERIFY_X509_STRICT
def con(host,c=ctx,ua=UA):
    s=socket.create_connection(("127.0.0.1",PORT),20); s.settimeout(60)
    s.sendall(f"CONNECT {host}:443 HTTP/1.1\r\nHost: {host}:443\r\nUser-Agent: {ua}\r\n\r\n".encode())
    r=b""
    while b"\r\n\r\n" not in r:
        d=s.recv(1)
        if not d: raise IOError("proxy closed")
        r+=d
    if b" 200 " not in r.split(b"\r\n")[0]: raise IOError(r.split(b"\r\n")[0].decode())
    return c.wrap_socket(s,server_hostname=host)
def req(t,host,m="GET",path="/",body=b"",main=True):
    h=f"{m} {path} HTTP/1.1\r\nHost: {host}\r\nUser-Agent: {UA}\r\nAccept: text/html\r\nAccept-Encoding: gzip\r\nSec-Fetch-Dest: {'document' if main else 'empty'}\r\n"
    if m=="POST": h+=f"Content-Type: text/plain\r\nContent-Length: {len(body)}\r\n"
    t.sendall(h.encode()+b"\r\n"+body)
    f=t.makefile("rb"); st=f.readline()
    if not st: raise IOError("cut off without an answer")
    L=None;ch=False;n=0
    while True:
        l=f.readline().strip().lower()
        if not l: break
        if l.startswith(b"content-length:"): L=int(l.split(b":")[1])
        if l.startswith(b"transfer-encoding:"): ch=b"chunked" in l
    if st.split()[1] in (b"204",b"304"): return st.decode().strip()+" 0"
    if ch:
        while True:
            k=int(f.readline().split(b";")[0],16); n+=k
            if k: f.read(k)
            f.readline()
            if not k: break
    elif L is not None: n=len(f.read(L)); assert n==L,"short body"
    else: n=len(f.read())
    return st.decode().strip()+f" {n}"
def t(name,fn):
    b=time.time()
    try: r=fn()
    except Exception as e: r=f"BROKEN {type(e).__name__}: {e}"
    print(f"{name}: {r}  [{time.time()-b:.1f}s]",flush=True)
def idle(host,wait,m,body=b""):
    c=con(host); a=req(c,host); time.sleep(wait); return a+" | then "+req(c,host,m,"/",body)
def many():
    hs=["www.wikipedia.org","github.com","www.debian.org","www.apache.org","www.python.org","www.mozilla.org","www.bbc.com","www.cloudflare.com"]*8
    def one(h):
        try: return req(con(h),h).split()[1]
        except Exception as e: return f"BROKEN({h}:{e})"
    with cf.ThreadPoolExecutor(32) as ex: r=list(ex.map(one,hs))
    return {x:r.count(x) for x in set(r)}
t("page",lambda:req(con("www.wikipedia.org"),"www.wikipedia.org"))
t("kept 12s, GET",lambda:idle("www.debian.org",12,"GET"))
t("kept 12s, POST",lambda:idle("www.debian.org",12,"POST",b"x"*2000))
t("kept 12s, POST apache",lambda:idle("www.apache.org",12,"POST",b"x"*2000))
t("no such site",lambda:req(con("no-such-site-zzq1.com"),"no-such-site-zzq1.com"))
t("no such site, form",lambda:req(con("no-such-site-zzq2.com"),"no-such-site-zzq2.com","POST",b"y"*300000 and "/",b"y"*300000))
t("expired certificate",lambda:req(con("expired.badssl.com"),"expired.badssl.com"))
def exp2():
    try: req(con("expired.badssl.com"),"expired.badssl.com"); return "filtered?"
    except ssl.SSLCertVerificationError as e: return "browser judges it itself: "+e.verify_message
t("expired certificate, reload",exp2)
t("64 pages at once",many)
bad=ssl.create_default_context(); BUA=UA+" Other"
def untrusting():
    o=[]
    for h in ["www.python.org","www.mozilla.org","www.debian.org","github.com","www.apache.org"]:
        try: con(h,bad,BUA).close(); o.append("ok")
        except Exception as e: o.append(str(e)[-60:])
        time.sleep(1)
    return o
t("browser without the certificate",untrusting)
t("trusted browser still filtered",lambda:con("www.python.org").getpeercert()["issuer"][-1])
