"""Run `python tools/check_print.py` after changing the print model or its cubes."""
from pathlib import Path
import numpy as np
from scipy.ndimage import map_coordinates
from bake import PRINTS, reference_print, NEG_SIZE, PAPER_SIZE, grid, negative, paper_coord, paper_print, enlarger, paper_develop


def read_cube(name, size):
    path = Path(__file__).resolve().parents[1] / 'app/src/main/assets' / (name + '.rgb')
    return np.fromfile(path, '<f2').astype('f4').reshape(size, size, size, 4)[..., :3]


def lookup(cube, inputs):
    coords = inputs[:, ::-1].T * (cube.shape[0]-1)
    return np.stack([map_coordinates(channel, coords, order=1, mode='nearest')
                     for channel in cube.transpose(3, 0, 1, 2)], -1)


def main():
    film = read_cube('negative', NEG_SIZE)
    paper = read_cube('paper', PAPER_SIZE)

    def simulate(rgb):
        return lookup(paper, paper_coord(lookup(film, rgb)))

    # Raising enlarger exposure must darken this same negative, not remake it.
    neutral = np.repeat(np.linspace(.16, .82, 32)[:, None], 3, axis=1)
    cmy = negative(neutral)
    assert (np.diff(cmy, axis=0) > 0.).all()
    assert (np.diff(enlarger(cmy), axis=0) < 0.).all()
    assert (np.diff(paper_develop(enlarger(cmy)), axis=0) < 0.).all()
    assert (paper_print(cmy, .2) < paper_print(cmy, -.2)).all()
    # Check the entire two-stage transform, including interpolation of RGBA16F.
    rgb = grid(33)
    result = simulate(rgb).reshape(33,33,33,3)
    for channel in range(3):
        assert np.min(np.diff(result[...,channel],axis=2-channel)) >= 0.
    greys = simulate(np.repeat(np.linspace(0.,1.,256)[:,None],3,axis=1))
    assert np.all(np.diff(greys,axis=0) > 0.)
    assert np.ptp(greys[-1])*255 < 2
    # The user's approved 0.4.0 digital swatches, not a film-stock accuracy claim.
    anchors = [[193,134,117],[153,90,75],[67,134,231],[129,151,52],[200,212,227]]
    original = [[198,141,124],[156,88,75],[61,137,224],[130,153,67],[205,217,227]]
    rgb=np.array(anchors)/255.
    base=255*paper_print(negative(rgb),calibrated=False)
    assert np.all(np.max(abs(base-original),axis=1)<[4,4,6,6,4])
    printed=255*simulate(rgb)
    # Skin is still tied to the approved patches; check whether blue, foliage
    # and light textiles move towards the reference without losing their hue.
    assert np.all(np.max(abs(printed[:2]-original[:2]),axis=1)<4)
    ref=255*reference_print(rgb)
    err=np.linalg.norm(printed-ref,axis=1)
    before=np.linalg.norm(base-ref,axis=1)
    print('Colour anchor distances to Portra: before',before.round(2),'after',err.round(2))
    assert (err < before).all() and (err[2:4] < .75*before[2:4]).all()
    sky,leaf,light=printed[2:]
    assert sky[2]-sky[1]>50 and sky[1]-sky[0]>42
    assert leaf[1]>leaf[0]+10 and leaf[0]>leaf[2]+40
    assert abs(light-original[4]).max()<6
    assert greys[-1].min()*255>248 and np.diff(greys[235:250,1]).sum()*255>11
    samples = np.random.default_rng(104).uniform(0,1,(48000,3))
    error = np.max(np.abs(simulate(samples)-paper_print(negative(samples))),axis=1)*255
    print('Two-cube error: mean, P95, max', error.mean(), np.percentile(error,95), error.max())
    assert np.percentile(error,95) < .6 and error.max() < 4.
    # Repeat the exposure, gamut and interpolation checks for each mobile print.
    for stock, name in PRINTS.items():
        if stock=='daily':
            continue
        paper = read_cube(name,PAPER_SIZE)
        assert np.isfinite(paper).all() and paper.min()>=0 and paper.max()<=1
        result = simulate(grid(33)).reshape(33,33,33,3)
        for channel in range(3):
            assert np.min(np.diff(result[...,channel],axis=2-channel))>=0, stock
        wedge = simulate(np.repeat(np.linspace(0.,1.,256)[:,None],3,axis=1))
        assert (np.diff(wedge,axis=0)>0).all() and min(wedge[-1])*255>248, stock
        skin = 255*simulate(rgb[:2])
        if stock=='silver':
            assert np.ptp(paper,axis=3).max()==0 and np.ptp(result,axis=3).max()==0
        else:
            assert (skin[:,0]>skin[:,1]).all() and (skin[:,1]>skin[:,2]).all(), stock
        error = np.max(np.abs(simulate(samples)-paper_print(negative(samples),stock=stock)),axis=1)*255
        print(stock,'mean, P95, max',error.mean(),np.percentile(error,95),error.max())
        assert np.percentile(error,95)<.6 and error.max()<4., stock



if __name__ == '__main__':
    main()
