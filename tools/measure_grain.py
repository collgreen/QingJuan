"""Measure texture in scan/print JPEGs at a common short side. No source pixels are baked."""
import argparse
import csv
from pathlib import Path
import numpy as np
from PIL import Image, ImageOps
from scipy.ndimage import gaussian_filter

BANDS = [(14,58),(58,105),(105,155),(155,205),(205,238),(238,250)]


def measure(path, scan=False):
    with Image.open(path) as original:
        image = ImageOps.exif_transpose(original).convert('RGB')
    scale = 3072 / min(image.size)
    if scale != 1:
        image = image.resize(tuple(round(x*scale) for x in image.size), Image.Resampling.LANCZOS)
    w, h = image.size
    left, top, right, bottom = int(w*.05), int(h*.055), int(w*.95), int(h*.91)
    # Only these two local scans have potentially shutter-affected borders.
    if scan and path.stem.endswith('19'):
        bottom = int(h*.625)
    if scan and path.stem.endswith('37'):
        top = int(h*.21)
    nx, ny = (right-left)//64, (bottom-top)//64
    pixels = np.asarray(image.crop((left,top,left+nx*64,top+ny*64)),dtype='f')
    blocks = pixels.reshape(ny,64,nx,64,3).transpose(0,2,1,3,4).reshape(-1,64,64,3)
    weights = np.array([.213,.715,.072],dtype='f')
    y = blocks @ weights
    means = y.mean((1,2))
    # Filter out structure by variation between the sixteen 16x16 subpatches.
    flat = y.reshape(len(y),4,16,4,16).mean((2,4)).std((1,2))
    for low,high in BANDS:
        usable = np.flatnonzero((means>=low)&(means<high)&(flat<4))
        idx = usable[flat[usable].argsort()[:45]]
        if len(idx)<3:
            continue
        patch = blocks[idx]
        residual = patch - gaussian_filter(patch,(0,2,2,0))
        grey = residual @ weights
        variance = grey.var((1,2))
        lag = ((grey[:,:,1:]*grey[:,:,:-1]).mean((1,2)) +
               (grey[:,1:]*grey[:,:-1]).mean((1,2)))*.5/np.maximum(variance,1e-6)
        rb = (residual[...,0]-residual[...,2]).std((1,2))
        values = [np.median(x) for x in (means[idx],np.sqrt(variance),lag,rb)]
        yield [path.stem,low,high,len(idx),*np.round(values,3)]


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('source',type=Path)
    parser.add_argument('csv',type=Path)
    parser.add_argument('--scans',action='store_true',help='Mask shutter borders on reference scans 19 and 37')
    args = parser.parse_args()
    files = sorted(args.source.glob('*.jpg'))
    if not files or args.csv.suffix.lower()!='.csv':
        parser.error('Provide a JPEG directory and an output .csv path')
    with args.csv.open('w',encoding='utf-8-sig',newline='') as stream:
        writer = csv.writer(stream)
        writer.writerow(['image','low','high','patches','mean_y','hp_y_sd','lag1','hp_rb_sd'])
        for file in files:
            writer.writerows(measure(file,args.scans))
