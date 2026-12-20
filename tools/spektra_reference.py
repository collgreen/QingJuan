"""Run the actual SpektraLab reference engine OFFLINE. Never sends images off device.

Use the upstream engine/tests Python binding with a locally built Vulkan library.
Source files, output photographs and optional material calibration stay separate.
"""
import argparse
import json
from pathlib import Path
import sys

import numpy as np
from PIL import Image, ImageOps

# key, display name, upstream negative (or slide), print paper, chart stem
# None means direct positive scan; the engine still expects a valid inactive paper.
ROLLS = {
    'portra400': ('Portra 400','kodak_portra_400','kodak_portra_endura','portra400_endura'),
    'ultramax400': ('UltraMax 400','kodak_ultramax_400','kodak_portra_endura','ultramax400_endura'),
    'c200': ('Fujifilm C200','fujifilm_c200','fujifilm_crystal_archive_typeii','c200_crystal'),
    'gold200': ('Gold 200','kodak_gold_200','kodak_portra_endura','gold200_endura'),
    'ektar100': ('Ektar 100','kodak_ektar_100','kodak_portra_endura','ektar100_endura'),
    'pro400h': ('Pro 400H','fujifilm_pro_400h','fujifilm_crystal_archive_typeii','pro400h_crystal'),
    'velvia100': ('Velvia 100','fujifilm_velvia_100',None,'velvia100_scan'),
    'vision500t': ('VISION3 500T','kodak_vision3_500t','kodak_2383','vision500t_2383'),
}
STOCKS = {label:film for label,film,_,_ in ROLLS.values()}
PAPERS = {film:paper for _,film,paper,_ in ROLLS.values()}


def render(engine, pixels, film, chart=False):
    params = dict(film_stock=film, print_stock=PAPERS[film] or 'kodak_portra_endura',
                  scan_film=PAPERS[film] is None, input_color_space='sRGB',
                  input_cctf_decoding=True, output_color_space='sRGB', output_cctf_encoding=True,
                  auto_exposure=False, grain_active=False, glare_active=False, halation_active=not chart)
    with engine.open(pixels, params) as session:
        actual = session.reply['params']
        if not all(actual.get(k)==v for k,v in params.items()):
            raise ValueError('Reference engine did not use the requested material or input settings')
        rgba, _ = session.render('full')
        if rgba.shape[:2] != pixels.shape[:2]:
            raise ValueError('Unexpected reference frame dimensions')
        return rgba[..., :3], actual


def measure(engine, destination, stock):
    # BGR lattice order. Patches, not single pixels: sample only the interior
    # to isolate the print response from spatial operations in the engine.
    axis=np.linspace(0.,1.,17,dtype='f')
    b,g,r=np.meshgrid(axis,axis,axis,indexing='ij')
    pixels=np.stack([r,g,b],axis=-1).reshape(-1,3)
    side=24
    img=np.pad(pixels,((0,72*72-len(pixels)),(0,0))).reshape(72,72,3)
    patches=img.repeat(side,axis=0).repeat(side,axis=1)
    chart,_=render(engine,patches,stock,chart=True)
    centres=chart.reshape(72,side,72,side,3)[:,10:14,:,10:14,:].mean((1,3))
    table=centres.reshape(-1,3)[:len(pixels)].reshape(17,17,17,3)
    print('Neutral wedge',np.round(table[range(17),range(17),range(17)]/257,1))
    np.save(destination,np.rint(table).astype('<u2'))


def validate(engine, stock):
    # Independent, off-grid colours through the real engine. This is a colour
    # comparison (mean absolute sRGB code difference), not a perceptual metric.
    from bake import negative, paper_print, paper_coord
    from check_print import lookup, read_cube
    rng=np.random.default_rng(71027)
    values=rng.random((32,32,3),dtype='f')
    chart,_=render(engine,values.repeat(24,axis=0).repeat(24,axis=1),stock,chart=True)
    target=chart.reshape(32,24,32,24,3)[:,10:14,:,10:14,:].mean((1,3)).reshape(-1,3)/65535.
    values=values.reshape(-1,3)
    old=paper_print(negative(values),calibrated=False)
    targets=[key for key,(_,film,_,_) in ROLLS.items() if stock==film]
    if stock=='kodak_portra_400': targets.append('paper')
    for name in targets:
        new=lookup(read_cube(name,65),paper_coord(lookup(read_cube('negative',33),values)))
        errors=[np.abs(v-target).mean(axis=1)*255 for v in (old,new)]
        print(stock,name,'independent 1024 sRGB colour patches: mean absolute error before/after',
              *(round(v.mean(),3) for v in errors))
        if errors[1].mean()>=.85*errors[0].mean():
            raise ValueError('Adapted print does not approach reference on unseen colours')


def compare(engine, source, destination):
    destination.mkdir(exist_ok=True,parents=True)
    files=sorted(source.glob('*_INPUT.jpg'))
    if not files: raise ValueError('Expected paired camera JPEGs')
    metadata={}
    for i,path in enumerate(files,1):
        with Image.open(path.with_name(path.name.replace('_INPUT.jpg','.jpg'))) as shot:
            mirror=json.loads(shot.getexif()[270])['side']=='front'
        with Image.open(path) as im:
            aligned=ImageOps.exif_transpose(im).convert('RGB')
        aligned.thumbnail((1536,1536),Image.Resampling.LANCZOS)
        for label,film in STOCKS.items():
            rgb,params=render(engine,np.asarray(aligned,dtype='f')/255.,film)
            result=Image.fromarray(np.rint(rgb/257.).astype('u1'))
            if mirror: result=ImageOps.mirror(result)
            result.save(destination/f'{i:02d}-{label}.jpg',quality=97,subsampling=0)
            metadata[label]=params
        print(i,path.name,aligned.size,flush=True)
    (destination/'settings.json').write_text(json.dumps(metadata,indent=2),encoding='utf8')


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('checkout',type=Path,help='SpektraLab source checkout')
    parser.add_argument('library',type=Path,help='Built spektralab_engine.dll')
    parser.add_argument('resources',type=Path,help='Engine resources including compiled Vulkan shaders')
    parser.add_argument('--source',type=Path)
    parser.add_argument('--destination',type=Path)
    parser.add_argument('--chart',type=Path)
    parser.add_argument('--stock',choices=PAPERS,default='kodak_portra_400')
    parser.add_argument('--validate',action='store_true')
    parser.add_argument('--all',action='store_true',help='Validate every reference stock, or write all --chart files to a directory')
    args=parser.parse_args()
    if bool(args.source)!=bool(args.destination) or not (args.chart or args.source or args.validate):
        parser.error('Use --source and --destination for photos, or --chart for a reference lattice')
    sys.path.insert(0,str(args.checkout.resolve()/'engine/tests'))
    from spk_ctypes import Engine
    with Engine(library=args.library.resolve(),resources=args.resources.resolve()) as engine:
        print(engine.build_info,engine.capabilities()['backend'].get('gpu'))
        if args.chart and args.all: args.chart.mkdir(exist_ok=True,parents=True)
        for _,stock,_,stem in ROLLS.values():
            if not args.all and stock!=args.stock: continue
            if args.chart: measure(engine,args.chart/(stem+'_srgb.npy') if args.all else args.chart,stock)
            if args.validate: validate(engine,stock)
        if args.source: compare(engine,args.source,args.destination)
