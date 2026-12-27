from pathlib import Path
from xml.etree import ElementTree as XML
from zipfile import ZipFile
import re,sys,os
from apk_security import check_entries

for module in ('app','feature/scanner'):
    folder = Path(module)/'src/main'
    keys=[]
    for lang in ('values','values-ar'):
        entries=[e for xml in sorted((folder/'res'/lang).glob('*.xml'))
                 for e in XML.parse(xml).getroot() if e.tag == 'string']
        table={e.attrib['name']:re.findall(r'%\d+\$[sd]',''.join(e.itertext())) for e in entries}
        assert len(entries)==len(table), module
        keys.append(table)
    assert keys[0]==keys[1],module
    refs=set().union(*(set(re.findall(r'R\.string\.(\w+)',p.read_text())) for p in folder.rglob('*.kt')))
    assert refs<=keys[0].keys(),refs-keys[0].keys()
    print(module,len(keys[0]),'keys and formats match')

for arg in sys.argv[1:]:
    apk=Path(arg)
    size=apk.stat().st_size
    with ZipFile(apk) as z:
        check_entries(z, release="release" in apk.name)
        libs=[x for x in z.infolist() if x.filename.endswith('.so')]
        assert libs and all(x.filename.startswith('lib/arm64-v8a/') for x in libs)
        assert any(x.filename.endswith('/libopencv_java4.so') for x in libs)
        assert any(x.filename.endswith('/libaradetector.so') for x in libs)
        assert not any(x.endswith(('yolo11n_doc_seg.bin','yolo11n_doc_seg.param')) for x in z.namelist())
        assert not any(x.lower().endswith('.gguf') for x in z.namelist())
        cv=sum(x.compress_size for x in libs if 'opencv' in x.filename)
    msg=f'{apk.name} · {size:,} bytes · {size/1e6:.6f} MB · compressed OpenCV {cv:,} bytes'
    print(msg)
    if 'GITHUB_STEP_SUMMARY' in os.environ:
        with open(os.environ['GITHUB_STEP_SUMMARY'],'a') as f: print(msg,file=f)
    assert size<50_000_000,msg
    if 'debug' in apk.name: assert size<50_000_000,msg

    import hashlib, struct, subprocess
    print(hashlib.sha256(apk.read_bytes()).hexdigest())
    if os.environ.get("ANDROID_HOME"):
        tool=Path(os.environ["ANDROID_HOME"])/"build-tools/35.0.0/aapt"
        perms=subprocess.check_output([tool,"dump","permissions",apk],text=True)
        if "release" in apk.name:
            badging=subprocess.check_output([tool,"dump","badging",apk],text=True)
            assert "application-debuggable" not in badging
            assert "package: name='ai.tahadeab.aravision'" in badging
        print(perms)
        assert "android.permission.CAMERA" in perms
        assert not set(re.findall(r"android\.permission\.\w+",perms))-{"android.permission.USE_BIOMETRIC","android.permission.USE_FINGERPRINT","android.permission.CAMERA","android.permission.WAKE_LOCK","android.permission.FOREGROUND_SERVICE","android.permission.INTERNET","android.permission.ACCESS_NETWORK_STATE","android.permission.RECEIVE_BOOT_COMPLETED","android.permission.REQUEST_INSTALL_PACKAGES"}
    with ZipFile(apk) as z:
        assert not any(n.lower().endswith((".tflite",".onnx",".binmodel",".safetensors",".pt",".ggml")) for n in z.namelist())
        for lib in libs:
            data=z.read(lib)
            assert data[:6]==b'\x7fELF\x02\x01'
            start=struct.unpack_from("<Q",data,32)[0]
            step,count=struct.unpack_from("<HH",data,54)
            aligns=[struct.unpack_from("<Q",data,p+48)[0] for p in range(start,start+step*count,step) if struct.unpack_from("<I",data,p)[0]==1]
            print(lib.filename,"16K ELF ready:",min(aligns)>=16384,aligns)
            assert min(aligns)>=16384, lib.filename
