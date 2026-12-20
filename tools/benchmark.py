"""Compare released shader assets and the current renderer on an emulator."""
import argparse
import base64
import json
from pathlib import Path
import re
import subprocess
import zipfile
from PIL import Image


def benchmark(serial, source, selection, baseline, portrait=False, film=False, print_pair=False):
    if not re.fullmatch(r'emulator-\d+', serial):
        raise ValueError('Use a disposable emulator')
    adb = ['adb', '-s', serial]
    pkg = 'studio.hikari.camera'
    directory = 'cache/bench'
    references = ['0.4.0','0.4.1']
    if portrait: references = ['0.4.2']
    if film: references = ['0.5.0']
    if print_pair: references = ['0.6.0']
    folders = [directory+'/'+v.replace('.','') for v in references]
    subprocess.run(adb + ['shell','run-as',pkg,'mkdir','-p',*folders],check=True)

    def push(name, data):
        command = f"run-as {pkg} sh -c 'base64 -d > {directory}/{name}'"
        subprocess.run(adb + ['shell','-T',command],input=base64.encodebytes(data),check=True)

    for version in references:
        with zipfile.ZipFile(Path('dist') / f'晴卷-{version}.apk') as apk:
            for name in apk.namelist():
                if name.startswith('assets/') and name.endswith(('.rgb','.rgba','.frag')):
                    push(version.replace('.','')+'/'+Path(name).name,apk.read(name))
    files = sorted(source.glob('*_INPUT.jpg'))
    jobs=[]
    for i,index in enumerate(selection):
        path=files[index-1]
        if portrait:
            meta=dict(side='front',retouch=True)
        else:
            with Image.open(path.with_name(path.name.replace('_INPUT.jpg', '.jpg'))) as image:
                meta=json.loads(image.getexif()[270])
        stamp=int(path.stem.split('_')[-2])
        jobs.append(dict(mirror=meta['side']=='front',retouch=meta['retouch'],seed=(stamp%1000)/1000))
        push(f'{i}.jpg',path.read_bytes())
    push('jobs.json',json.dumps(jobs).encode())
    versions=','.join(v.replace('.','') for v in references)
    if not baseline: versions+=',current'
    command=['shell','am','instrument','-w','-e','bench','true','-e','versions',versions,'-e','class',
             pkg+'.RendererBenchmark',pkg+'.test/androidx.test.runner.AndroidJUnitRunner']
    log=subprocess.check_output(adb+command).decode()
    if 'OK (1 test)' not in log:
        raise RuntimeError(log)
    for name in ['gpu.txt','ms.csv']:
        print(subprocess.check_output(adb+['exec-out','run-as',pkg,'cat',f'{directory}/{name}']).decode().strip())


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('serial')
    parser.add_argument('source',type=Path)
    parser.add_argument('--selection',type=int,nargs='+')
    mode=parser.add_mutually_exclusive_group()
    mode.add_argument('--print-pair',action='store_true',help='Compare 0.6.0 with the current print')
    mode.add_argument('--film',action='store_true',help='Compare 0.5.0 with current using paired captures')
    mode.add_argument('--portrait',action='store_true',help='Compare 0.4.2 with current using front-camera inputs')
    parser.add_argument('--baseline',action='store_true')
    args=parser.parse_args()
    selection=args.selection or ([1,2,3,4,4,3,2,1] if args.portrait else [1,3,8])
    benchmark(args.serial,args.source,selection,args.baseline,args.portrait,args.film,args.print_pair)
