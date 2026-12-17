"""Offline release metadata. Use a separate RSA PEM key and explicit expiry."""
import base64, hashlib, json, os, re, subprocess, sys, zipfile
from pathlib import Path

def run(*args):
    return subprocess.check_output(args)

apk, repo, channel, expiry, notes, key = sys.argv[1:]
assert channel in ('stable','beta') and re.fullmatch(r'[\w-]+/[\w-]+',repo)
if repo.lower() == "tahadeab-ai/aravision-ai":
    raise ValueError("Use a separate binary repository")
cert, = re.findall(r'Signer #\d+ certificate SHA-256 digest: ([a-f0-9]{64})',
                   run('apksigner','verify','--verbose','--print-certs',apk).decode())
info = run('aapt','dump','badging',apk).decode()
pkg, code, version = re.search(r"package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'",info).groups()
sdk = int(re.search("sdkVersion:'(\\d+)'",info)[1])
abis = sorted({n.split('/')[1] for n in zipfile.ZipFile(apk).namelist() if n.startswith('lib/')})
assert abis == ['arm64-v8a']
public = run('openssl','pkey','-in',key,'-pubout','-outform','DER')
apk_public, = re.findall(r'Signer #1 public key SHA-256 digest: ([a-f0-9]{64})',
                        run('apksigner','verify','--verbose','--print-certs',apk).decode())
kid = hashlib.sha256(public).hexdigest()
assert kid != apk_public
data = dict(channel=channel,package=pkg,versionName=version,versionCode=int(code),minSdk=sdk,
            abi=abis[0],notes=json.loads(Path(notes).read_text('utf8')),bytes=os.stat(apk).st_size,
            expiry=int(expiry),sha256=hashlib.sha256(Path(apk).read_bytes()).hexdigest(),
            signer=cert,keyId=kid,url=f'https://github.com/{repo}/releases/download/android-{code}/AraVision.apk')
assert all(data['notes'][k].strip() for k in ('ar','en'))
payload=json.dumps(data,sort_keys=True,separators=(',',':')).encode()
signature=subprocess.run(['openssl','dgst','-sha256','-sign',key],input=payload,check=True,stdout=subprocess.PIPE).stdout
Path('manifest.json').write_bytes(payload)
Path('manifest.sig').write_bytes(base64.b64encode(signature))
