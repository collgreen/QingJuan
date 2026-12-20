"""Replay local Hikari input JPEGs with the current debug renderer.

Run after installDebug and installDebugAndroidTest, on a disposable emulator.
Inputs are copied to debug private cache only; the phone shots remain unchanged.
"""
import argparse
import base64
import io
import json
from pathlib import Path
import re
import subprocess
from PIL import Image


def replay(serial, source, destination, *, front=False, no_retouch=False, film=None, grain=None, proof_edge=0):
    if not re.fullmatch(r'emulator-\d+', serial):
        raise ValueError('Specify the emulator serial, e.g. emulator-5562')
    adb = ['adb', '-s', serial]
    package = 'studio.hikari.camera'
    files = sorted(source.glob('*_INPUT.jpg'))
    if not files or source.resolve() == destination.resolve():
        raise ValueError('Supply paired Hikari JPEGs and a separate output directory')
    destination.mkdir(exist_ok=True, parents=True)
    jobs = []
    for path in files:
        if front:
            # Legacy front-camera inputs predate capture diagnostic tags.
            meta = dict(side='front',retouch=True)
        else:
            with Image.open(path.with_name(path.name.replace('_INPUT.jpg', '.jpg'))) as image:
                meta = json.loads(image.getexif()[270])
        stamp = int(path.stem.split('_')[-2])
        jobs.append(dict(film=film or meta.get('film','daily'),grain=meta.get('grain',True) if grain is None else grain,
                         edge=proof_edge, mirror=meta['side']=='front', retouch=meta['retouch'] and not no_retouch, seed=(stamp%1000)/1000))
    def push(name,data):
        command = f"run-as {package} sh -c 'base64 -d > cache/proof/{name}'"
        subprocess.run(adb + ['shell','-T',command],input=base64.encodebytes(data),check=True)
    subprocess.run(adb + ['shell','run-as',package,'mkdir','-p','cache/proof'],check=True)
    for i,path in enumerate(files):
        push(f'in{i}.jpg',path.read_bytes())
    push('replay.json',json.dumps(jobs).encode())
    command = ['shell','am','instrument','-w','-e','proof','true','-e','class',
               package+'.SampleReplay',package+'.test/androidx.test.runner.AndroidJUnitRunner']
    log = subprocess.check_output(adb+command).decode()
    if 'OK (1 test)' not in log:
        raise RuntimeError(log)
    for i,path in enumerate(files):
        data = subprocess.check_output(adb+['exec-out','run-as',package,'cat',f'cache/proof/out{i}.jpg'])
        with Image.open(io.BytesIO(data)) as image:
            image.load()
            print(i,image.size,len(data))
        (destination/path.name.replace('_INPUT.jpg','_PROOF.jpg')).write_bytes(data)


if __name__=='__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('serial')
    parser.add_argument('source', type=Path)
    parser.add_argument('destination', type=Path)
    parser.add_argument('--front',action='store_true',help='All inputs are unmirrored selfies; ignore capture metadata')
    parser.add_argument('--no-retouch',action='store_true',help='Render film only, for paired evaluation')
    from spektra_reference import ROLLS
    parser.add_argument('--film',choices=('daily',*ROLLS,'silver'),help='Override the recorded stock')
    parser.add_argument('--grain',action=argparse.BooleanOptionalAction,default=None,help='Override recorded grain setting')
    parser.add_argument('--proof-edge',type=int,default=0,help='Limit long edge for fast colour proofs (0 = native)')
    args=parser.parse_args()
    replay(args.serial, args.source, args.destination, front=args.front, no_retouch=args.no_retouch, film=args.film, grain=args.grain, proof_edge=args.proof_edge)
