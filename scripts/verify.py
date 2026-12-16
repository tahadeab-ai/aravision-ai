from pathlib import Path
from xml.etree import ElementTree as XML
from zipfile import ZipFile
import re,sys,os

for module in ('app','feature/scanner'):
    folder = Path(module)/'src/main'
    keys=[]
    for lang in ('values','values-ar'):
        entries=XML.parse(folder/'res'/lang/'strings.xml').getroot()
        table={e.attrib['name']:re.findall(r'%\d+\$[sd]',e.text) for e in entries}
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
        libs=[x for x in z.infolist() if x.filename.endswith('.so')]
        assert libs and all(x.filename.startswith('lib/arm64-v8a/') for x in libs)
        assert any(x.filename.endswith('/libopencv_java4.so') for x in libs)
        assert not any(x.lower().endswith('.gguf') for x in z.namelist())
        cv=sum(x.compress_size for x in libs if 'opencv' in x.filename)
    msg=f'{apk.name} · {size:,} bytes · {size/1e6:.6f} MB · compressed OpenCV {cv:,} bytes'
    print(msg)
    if 'GITHUB_STEP_SUMMARY' in os.environ:
        with open(os.environ['GITHUB_STEP_SUMMARY'],'a') as f: print(msg,file=f)
    if 'debug' in apk.name: assert size<40_000_000,msg
