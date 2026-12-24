"""QA only: route a real Chromium request to the exact LAN-bound Android server.
Normal emulator redir targets the virtual Ethernet address, not necessarily
the actual Wi-Fi address. Fallback uses a disposable, assigned private source
alias, with an explicit-bind unprivileged Java TCP fixture after adb unroot. This is a
synthetic LAN peer, not proof of a physical phone connection.
No product changes or bypass of app-level checks.
"""
import http.client
import io
import ipaddress
import re
import socket
import subprocess
import os
import secrets
import tempfile
import zipfile
from pathlib import Path
import time

class _BufferSocket:
    def __init__(self,data):self.data=data
    def makefile(self,*args,**kwargs):return io.BytesIO(self.data)

def parse_http(raw):
    response=http.client.HTTPResponse(_BufferSocket(raw))
    response.begin()
    data=response.read(1024*1024+1)
    if len(data)>1024*1024:raise ValueError("fixture response too large")
    return response.status,response.getheaders(),data

def build_request(method,path,headers,body):
    if method not in ("GET","POST") or not path.startswith("/") or "\r" in path or "\n" in path:
        raise ValueError("fixture invalid method/path")
    out=[method+" "+path+" HTTP/1.1"]
    for key,value in headers.items():
        if not re.fullmatch(r"[A-Za-z0-9-]+",key) or "\r" in value or "\n" in value:
            raise ValueError("fixture header")
        out.append(key+": "+value)
    return ("\r\n".join(out)+"\r\n\r\n").encode("latin-1")+body

def private_ipv4(addr):
    return any(addr in ipaddress.ip_network(net) for net in ("10.0.0.0/8","172.16.0.0/12","192.168.0.0/16"))

def parse_interfaces(text):
    """Parse ip -o -4 addr show with strict interface names; never print IPs."""
    rows=[]
    for line in text.splitlines():
        m=re.match(r"^\d+:\s+([A-Za-z0-9_.-]+)(?:@\S+)?\s+inet\s+(\d+\.\d+\.\d+\.\d+/\d+)\b",line)
        if m:
            rows.append((m.group(1),ipaddress.IPv4Interface(m.group(2))))
    return rows

def select_alias(rows,guest):
    matches=[(name,ip) for name,ip in rows if ip.ip==guest]
    if len(matches)!=1:raise RuntimeError("fixture interface not unique")
    name,interface=matches[0]
    net=interface.network
    if not 8<=net.prefixlen<=29:raise RuntimeError("fixture subnet too small")
    occupied={ip.ip for _,ip in rows}
    # Avoid network/broadcast/common gateway addresses. /32 assignment adds only
    # a local route; this does not change the original link prefix or DHCP route.
    for offset in range(3,min(80,net.num_addresses-2)):
        candidate=net.broadcast_address-offset
        if candidate not in occupied and private_ipv4(candidate):
            return name,candidate
    raise RuntimeError("no disposable alias")

class Transport:
    def __init__(self,serial,guest,port):
        if not re.fullmatch(r"emulator-\d+",serial):raise ValueError("emulator only")
        self.adb=["adb","-s",serial]
        self.guest=ipaddress.IPv4Address(guest)
        self.port=int(port)
        if not private_ipv4(self.guest) or not 1<=self.port<=65535:raise ValueError("not a private target")
        self.authority=str(self.guest)+":"+str(self.port)
        self.redirect=None
        self.alias=None
        self.interface=None
        self.mode=None
        self.facts={}
        self.client_path=None
        self.stage="verify disposable emulator"
        self.bound_verified=False
        self.verify_emulator()
    def run(self,*args,timeout=15):
        p=subprocess.run(self.adb+list(args),stdout=subprocess.PIPE,stderr=subprocess.PIPE,timeout=timeout)
        if p.returncode:raise RuntimeError("fixture ADB command failed")
        return p.stdout
    def verify_emulator(self):
        if self.run("shell","getprop","ro.kernel.qemu").strip()!=b"1":
            raise RuntimeError("physical device forbidden")
        if not self.run("emu","avd","name").strip():raise RuntimeError("not local AVD")
    def wait_uid(self,rooted):
        deadline=time.monotonic()+35
        while time.monotonic()<deadline:
            try:
                self.run("wait-for-device",timeout=8)
                self.verify_emulator()
                uid=self.run("shell","id","-u",timeout=4).strip()
                if (uid==b"0")==rooted:return
            except (RuntimeError,subprocess.TimeoutExpired):pass
            time.sleep(.5)
        raise RuntimeError("fixture adb restart did not reach expected UID")
    def root(self):
        self.verify_emulator()
        if self.run("shell","getprop","ro.debuggable").strip()!=b"1":
            raise RuntimeError("disposable debuggable AVD required")
        self.run("root")
        self.wait_uid(True)
    def unroot(self):
        # Even if root failed, ensure the daemon is not knowingly left elevated.
        self.run("unroot")
        self.wait_uid(False)
    def setup(self):
        self.verify_emulator()
        self.stage="console redir probe"
        # Prefer the documented console redirect when actually reachable.
        with socket.socket() as s:s.bind(("127.0.0.1",0));candidate=s.getsockname()[1]
        try:
            self.run("emu","redir","add",f"tcp:{candidate}:{self.port}")
            self.redirect=candidate
            self.mode="console-redir"
            status,_,data=self.request("GET","/",{"Host":self.authority,"Connection":"close"},b"")
            if status==200 and b"UNVRSL" in data:
                self.facts={"transport":"documented_emulator_redir","nativeHttpListener":True,"consoleRedirReachedListener":True}
                return
        except (OSError,http.client.HTTPException,RuntimeError,ValueError,subprocess.TimeoutExpired):
            pass
        self.remove_redir()
        self.mode="synthetic-private-peer"
        self.stage="build explicit-bind fixture"
        self.prepare_client()
        self.stage="assign synthetic private alias"
        # Only the test AVD gets a second address. It is removed in close().
        try:
            self.root()
            rows=parse_interfaces(self.run("shell","ip","-o","-4","addr","show").decode("ascii","replace"))
            iface,alias=select_alias(rows,self.guest)
            self.interface=iface;self.alias=alias
            self.run("shell","ip","addr","add",str(alias)+"/32","dev",iface)
            added=parse_interfaces(self.run("shell","ip","-o","-4","addr","show").decode("ascii","replace"))
            if not any(n==iface and ip.ip==alias and ip.network.prefixlen==32 for n,ip in added):
                raise RuntimeError("fixture alias not present")
        finally:
            self.stage="unroot fixture"
            self.unroot()
        self.stage="bound-source native HTTP probe"
        # Listening socket must still belong to the exact QR endpoint. Do not
        # print ss output (it includes the private address).
        try:
            listeners=self.run("shell","ss","-ltn").decode("ascii","replace")
            exact_listen=re.search(re.escape(str(self.guest))+r"\]?:"+str(self.port)+r"\s",listeners) is not None
        except RuntimeError:exact_listen=False
        status,_,data=self.request("GET","/",{"Host":self.authority,"Connection":"close"},b"")
        if status!=200 or b"UNVRSL" not in data or not self.bound_verified:raise RuntimeError("valid fixture peer failed")
        self.stage="same-address denial"
        # A same-device source (the TV IP itself) must not receive the page.
        try:
            invalid=self.nc(build_request("GET","/",{"Host":self.authority,"Connection":"close"},b""),self.guest)
            invalid_status,_,_=parse_http(invalid)
            rejected=invalid_status!=200
        except (OSError,http.client.HTTPException,RuntimeError,ValueError,subprocess.TimeoutExpired):rejected=True
        if not rejected:raise RuntimeError("same-address peer accepted")
        self.facts={"transport":"synthetic_private_source_alias_explicit_bind_unrooted",
                "consoleRedirReachedListener":False,"nativeHttpListener":True,
                "exactPrivateSocketShownBySs":exact_listen,
                "sameAddressPeerNoPage":True,"fixtureUnrooted":True,
                "explicitSocketLocalAddressVerified":True,
                "physicalPhoneVerified":False}
    def remove_redir(self):
        if self.redirect is None:return
        try:self.run("emu","redir","del",f"tcp:{self.redirect}")
        finally:self.redirect=None
    def prepare_client(self):
        # Android build-tools are already installed in the phone CI job.
        # Compile an isolated shell class, not an APK or a product change.
        sdk=Path(os.environ.get("ANDROID_HOME",os.environ.get("ANDROID_SDK_ROOT","")))
        d8=sdk/"build-tools/35.0.0/d8"
        if not d8.is_file():raise RuntimeError("fixture d8 unavailable")
        source=Path(__file__).with_name("PhoneFixtureTcp.java")
        if not source.is_file():raise RuntimeError("fixture Java source missing")
        with tempfile.TemporaryDirectory() as directory:
            tmp=Path(directory);classes=tmp/"classes";dex=tmp/"dex"
            classes.mkdir();dex.mkdir()
            for cmd in (["javac","-encoding","UTF-8","-source","8","-target","8","-d",str(classes),str(source)],
                        [str(d8),"--min-api","26","--output",str(dex),str(classes/"qa/PhoneFixtureTcp.class")]):
                result=subprocess.run(cmd,stdout=subprocess.PIPE,stderr=subprocess.PIPE,timeout=60)
                if result.returncode:raise RuntimeError("fixture client compilation failed")
            package=tmp/"fixture.jar"
            with zipfile.ZipFile(package,"w",compression=zipfile.ZIP_STORED) as item:
                item.write(dex/"classes.dex","classes.dex")
            self.client_path="/data/local/tmp/unvrsl_phone_fixture_"+secrets.token_hex(8)+".jar"
            self.run("push",str(package),self.client_path,timeout=30)
            self.run("shell","chmod","444",self.client_path)
    def nc(self,raw,source):
        # No toybox nc: Android's outbound netcat code can ignore -s. Use an
        # actual Socket.bind(source) and verify getLocalAddress after connect.
        # Never pass the auth token/body via argv or print raw subprocess output.
        if self.run("shell","id","-u").strip()==b"0":raise RuntimeError("fixture client must be unprivileged")
        if not self.client_path:raise RuntimeError("fixture client absent")
        p=subprocess.run(self.adb+["shell","-T","env","CLASSPATH="+self.client_path,
            "app_process","/system/bin","qa.PhoneFixtureTcp",str(source),str(self.guest),
            str(self.port),str(len(raw))],input=raw,stdout=subprocess.PIPE,stderr=subprocess.PIPE,timeout=35)
        if b"BOUND_SOURCE_VERIFIED" not in p.stderr:
            # Safe generic phase marker; never include IP/token/response.
            for phase in ("ARGS","BIND","CONNECT","REQUEST","RESPONSE"):
                if ("FIXTURE_FAILURE_"+phase).encode() in p.stderr:
                    self.stage="explicit socket client "+phase.lower()
                    break
            raise RuntimeError("fixture explicit socket binding not verified")
        if source==self.alias:self.bound_verified=True
        if p.returncode and not p.stdout:raise RuntimeError("fixture bound TCP client failed")
        return p.stdout
    def request(self,method,path,headers,body):
        raw=build_request(method,path,headers,body)
        if self.mode=="console-redir":
            with socket.create_connection(("127.0.0.1",self.redirect),timeout=4) as connection:
                connection.settimeout(25);connection.sendall(raw)
                r=http.client.HTTPResponse(connection);r.begin();data=r.read(1024*1024+1)
                if len(data)>1024*1024:raise ValueError("fixture response too large")
                return r.status,r.getheaders(),data
        if self.mode!="synthetic-private-peer" or self.alias is None:raise RuntimeError("fixture transport absent")
        return parse_http(self.nc(raw,self.alias))
    def close(self):
        try:
            self.remove_redir()
            if self.alias is not None:
                try:
                    self.root()
                    rows=parse_interfaces(self.run("shell","ip","-o","-4","addr","show").decode("ascii","replace"))
                    if any(n==self.interface and ip.ip==self.alias and ip.network.prefixlen==32 for n,ip in rows):
                        self.run("shell","ip","addr","del",str(self.alias)+"/32","dev",self.interface)
                finally:
                    self.unroot()
                    self.alias=None
        finally:
            if self.client_path:
                try:self.run("shell","rm","-f",self.client_path)
                finally:self.client_path=None
