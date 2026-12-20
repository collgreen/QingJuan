"""Offline model for the Daylight print. Tuned for a rendered phone JPEG, not RAW.

Shared negative with print references measured using the native SpektraLab engine.
Material credits and terms: app/src/main/assets/materials/CHANGELOG.txt.
Each frame uses two RGBA16F cubes: RGB -> negative CMY and CMY -> selected print.
"""
from pathlib import Path
import numpy as np

NEG_SIZE = 33
PAPER_SIZE = 65
WL = np.arange(380., 781., 5.)[:, None]
LUMA = np.array([.2126, .7152, .0722])
# Each row is an effective RGB response under a neutral reference. A small
# overlap models energy routed to the adjacent records without inventing a
# unique scene spectrum from three channels. Each row integrates to one.
SENSITIVITY = np.array([[.965, .030, .005], [.018, .961, .021], [.006, .036, .958]])


def bell(center, width):
    return np.exp(-.5 * ((WL - center) / width)**2)


# Distinct synthetic dye sets. Negative densities describe a single pass;
# reflective paper is modelled with an effective double pass through its dyes.
NEG_DYES = bell([651, 546, 446], [54, 38, 45])
NEG_BASE = .07 + .18 * bell(423., 83.)
PAPER_SENS = bell([643, 541, 450], [31, 28, 26])
PRINT_LIGHT = (1. + (WL - 550.) * .001) * PAPER_SENS
PRINT_LIGHT /= PRINT_LIGHT.sum(axis=0)
PAPER_DYES = bell([636, 542, 444], [48, 36, 40])
PAPER_BASE = .021 + .012 * bell(426., 75.)
SCAN = bell([626, 535, 451], [33, 28, 25])
SCAN /= SCAN.sum(axis=0)


def decode(rgb):
    return np.where(rgb <= .04045, rgb / 12.92, ((rgb + .055) / 1.055)**2.4)


def develop(exposure, shift, speed):
    """Superpose fast and slow emulsions in stops relative to 18% exposure."""
    stops = np.log2((exposure + .0015) / .1815) + shift
    fast = 1 / (1 + np.exp(-speed * .84 * (stops + 2.65)))
    slow = 1 / (1 + np.exp(-speed * .93 * (stops - .65)))
    return .08 + .93 * fast + 1.21 * slow


SHIFT = np.array([.02, 0., -.035])
SPEED = np.array([1.035, 1., .97])


def negative(rgb):
    light = decode(rgb) @ SENSITIVITY.T
    return develop(light, SHIFT, SPEED)


def enlarger(cmy):
    """Light at each paper record, integrated through the exposed negative."""
    return 10. ** (-cmy @ NEG_DYES.T - NEG_BASE.T) @ PRINT_LIGHT


# The filter pack meters one reference negative. The calibrated printer curves
# stay fixed when changing paper speed, development or lamp exposure.
MID = np.full((1, 3), develop(.18, 0., 1.))
NEUTRAL_LIGHT = enlarger(MID)


def paper_develop(light, stops=0.):
    """D-logH curve of the three paper layers, positive light -> denser print."""
    log_h = np.log10(light / NEUTRAL_LIGHT) + stops * np.log10(2.)
    slope = np.array([3.15, 2.70, 3.13])
    dmax = np.array([1.25, 1.17, 1.30])
    return .012 + dmax / (1 + np.exp(.66 - slope * log_h))


def scan_density(cmy, stops=0.):
    paper = paper_develop(enlarger(cmy), stops)
    reflected = 10. ** (-2 * (paper @ PAPER_DYES.T) - PAPER_BASE.T)
    return -np.log10(reflected @ SCAN)


def interpolate(x, y, value):
    """Monotone Hermite interpolation avoids visible kinks in skies and faces."""
    slope = np.diff(y) / np.diff(x)
    tangent = np.r_[slope[0], 2 / (1/slope[:-1] + 1/slope[1:]), slope[-1]]
    i = np.clip(np.searchsorted(x, value, side='right') - 1, 0, len(x)-2)
    span = x[i+1] - x[i]
    t = np.clip((value-x[i])/span, 0., 1.)
    return (y[i] + (y[i+1]-y[i]) * t*t*(3-2*t) +
            span*t*(1-t)*((1-t)*tangent[i] - t*tangent[i+1]))


# Calibrate scanner cross-talk locally. A *single* mid-grey matrix keeps the
# real curvature of the material response away from mid-grey.
SCAN_MID = scan_density(MID)
SCAN_MATRIX = np.linalg.inv((scan_density(MID + np.eye(3)*.001) - SCAN_MID) / .001)
GREYS = np.array([0, 12, 24, 48, 80, 118, 142, 165, 194, 222, 235, 249, 255]) / 255.
# Reference print values for input with phone tone mapping already applied.
AIM = np.array([12, 18, 26, 47, 76, 117, 144, 169, 197, 225, 237, 249.5, 252.5]) / 255.
WEDGE = np.repeat(develop(decode(GREYS[:,None]), 0., 1.), 3, axis=1)
SCAN_AXIS = (scan_density(WEDGE) - SCAN_MID) @ SCAN_MATRIX


def print_layers(cmy, stops=0.):
    records = (scan_density(cmy, stops) - SCAN_MID) @ SCAN_MATRIX
    return np.column_stack([interpolate(SCAN_AXIS[:,i], AIM, records[:,i]) for i in range(3)])


def smooth(low, high, x):
    t = np.clip((x-low)/(high-low), 0., 1.)
    return t*t*(3-2*t)


# Daylight 0.4.0 reference: use negative exposure and dye separations as
# colour anchors. A paper near its shoulder can lose a weak colour record.
NEG_AXIS = develop(decode(GREYS), 0., 1.)
NEG_MID = -np.log10(NEUTRAL_LIGHT)
NEG_MATRIX = np.linalg.inv((-np.log10(enlarger(MID+np.eye(3)*.001))-NEG_MID)/.001)
EXPOSURES = np.linspace(0.,1.,4097)**2
DENSITIES = develop(EXPOSURES[:,None], SHIFT, SPEED)


def exposure_record(cmy):
    light = np.column_stack([np.interp(cmy[:,i], DENSITIES[:,i], EXPOSURES) for i in range(3)])
    x = np.clip(light @ np.linalg.inv(SENSITIVITY.T), 0., 1.)
    return np.where(x <= .0031308, 12.92*x, 1.055*x**(1/2.4)-.055)


def records(cmy, stops):
    dye = (-np.log10(enlarger(cmy))-NEG_MID) @ NEG_MATRIX + MID
    reference = interpolate(NEG_AXIS, AIM, dye)
    paper = print_layers(cmy, stops)
    # Soft limit on the change a strongly saturated print can make to the
    # negative's chromaticity. Do not extrapolate exhausted paper layers.
    return reference + .026*np.tanh((paper-reference)*10.)


# Sampled by tools/spektra_reference.py, ordered [blue,green,red,channel].
# The reference is used offline only: the APK still does two 3D fetches.
from spektra_reference import ROLLS
CHARTS = {key:stem for key,(_,_,_,stem) in ROLLS.items()}
PRINTS = {'daily':'paper', **{key:key for key in CHARTS}, 'silver':'silver'}


def read_chart(name):
    chart=np.load(Path(__file__).parent/'materials'/f'{name}_srgb.npy',allow_pickle=False)
    if chart.shape!=(17,17,17,3) or chart.dtype!=np.dtype('<u2'):
        raise ValueError(f'Invalid SpektraLab response: {name}')
    return chart/65535.


REFERENCES = {key:read_chart(file) for key,file in CHARTS.items()}


def reference_print(rgb, stock='portra400'):
    chart = REFERENCES[stock]
    pos = np.clip(rgb[:, ::-1],0.,1.) * 16.
    origin = np.minimum(pos.astype(int),15)
    weight = pos - origin
    result = np.zeros_like(rgb,dtype=float)
    for corner in np.ndindex(2,2,2):
        factor = np.where(corner,weight,1.-weight).prod(axis=1,keepdims=True)
        result += factor*chart[tuple((origin+corner).T)]
    return result


def match_print(rgb, scan, y, warm, stock):
    # A phone JPEG has already been exposed and display-mapped. Do not
    # double-print the white endpoint or inherit the Vulkan toe reversal.
    reference = reference_print(rgb, "portra400" if stock=="daily" else stock)
    diff = reference-scan
    tone = (diff @ LUMA)[:,None]
    chroma = diff-tone
    if stock != 'daily':
        # Let the reference decide both dye separation and midtone contrast.
        # Limit the *difference* from the mobile print near the ends of the
        # wedge: JPEG highlights have no extra stops for a desktop scan to use.
        body = smooth(.08,.315,y)*(1.-smooth(.66,.965,y))
        # Use the other two records to gate extreme opposing dyes. An input
        # channel must not lose contrast just because it is near zero.
        r,g,b=np.split(rgb,3,axis=1)
        body *= 1.-.72*smooth(.16,.68,r)*smooth(.72,1.,b)*(1.-smooth(.0,.32,g))
        protection = warm*(1.-smooth(.25,.50,np.ptp(rgb,axis=1,keepdims=True)))
        correction = body*(.88*(1.-.42*protection)*.16*np.tanh(tone/.16)
                         + .96*(1.-.29*protection)*.34*np.tanh(chroma/.34))
        # Small per-print balances after matching. The measured response,
        # rather than a saturation multiplier, supplies the stock's palette.
        balance = {
            'portra400': (.012,.003,-.005), 'ultramax400': (.001,0.,.007),
            'c200': (-.018,.009,.012), 'gold200': (.021,.006,-.021),
            'ektar100': (0.,-.004,.006), 'pro400h': (-.009,.010,.009),
            'velvia100': (0.,0.,0.), 'vision500t': (-.004,.004,.010),
        }
        correction += body*(1.-.65*protection)*np.array(balance[stock])
        correction *= 1.-.65*smooth(.78,1.,rgb)
        correction *= 1.-.35*smooth(.70,.98,g)*smooth(.43,.80,b)*(1.-smooth(.0,.32,r))
        # Ramp in upward dye corrections at the gamut floor rather than
        # pulling saturated primaries onto a flat, tinted shelf.
        correction *= np.where(correction>0.,.92+.08*smooth(.0,.16,rgb),1.)
        room = np.maximum(.018,np.where(correction<0.,scan*.43,(1.-scan)*.78))
        return scan + room*np.tanh(correction/room)
    mid = smooth(.07,.28,y)*(1.-smooth(.65,.96,y))
    chroma_weight = .55*mid*(1.-.60*warm)
    tone_weight = .46*mid*(1.-.67*warm)
    return (scan + tone_weight*.082*np.tanh(tone/.082)
            + chroma_weight*.165*np.tanh(chroma/.165))


def paper_print(cmy, stops=0., calibrated=True, stock="daily"):
    rgb = exposure_record(cmy)
    y = (rgb @ LUMA)[:,None]
    if stock=='silver':
        # Original single-record monochrome recipe, no upstream stock claim.
        # Meter in linear light with lower blue sensitivity and a silver toe.
        luminance = decode(rgb) @ np.array([.275,.645,.080])
        exposure = develop(luminance,-stops,1.)
        curve = np.array([8,12,17,34,66,116,149,178,208,231,241,249,253])/255.
        value = np.clip(interpolate(NEG_AXIS,curve,exposure),0.,1.)
        return np.repeat(value[:,None],3,axis=1)
    layers = records(cmy,stops)
    scanned = (layers @ LUMA)[:,None]
    reference = interpolate(NEG_AXIS,AIM,develop(decode(y), 0., 1.))
    grey = reference + .020*np.tanh((scanned-reference)*16.)
    delta = layers - scanned
    scale = np.linspace(0., 1., 257)
    neutral = records(negative(np.repeat(scale[:,None],3,axis=1)),0.)
    neutral -= (neutral @ LUMA)[:,None]
    offset = np.column_stack([np.interp(y[:,0],scale,c) for c in neutral.T])
    delta -= offset * smooth(.46, .95, y)
    # Scale chroma about the neutral axis. Keep leaf greens away from yellow,
    # let a blue sky retain a little cyan, and leave warm neutrals restrained.
    colour = delta @ np.array([[1.01, -.008, -.02], [-.045, .99, .055], [-.025, .065, 1.02]])
    colour -= (colour @ LUMA)[:,None]
    colour *= .985 - .07 * y**4
    r, g, b = np.split(rgb, 3, axis=1)
    # Use continuous opponent responses to avoid discontinuities between close hues.
    warm = smooth(.01, .16, r-g) * (1.-smooth(.30, .56, r-g)) * smooth(-.12, .04, g-b)
    foliage = smooth(.03, .32, g-b) * smooth(-.08, .08, g-r)
    # Protect the dense blue record in highly saturated signs and fabrics.
    blue = smooth(.38, .92, b - np.maximum(r, g))
    colour *= 1. - .10 * warm + .085 * blue
    colour += np.array([-.049, .012, .021]) * foliage
    grey += .012 * warm * (4*y*(1-y))
    # Scan-inspired crossover. Keep the bottom of the wedge gently violet,
    # let bright neutrals cool slightly, and retain a neutral white endpoint.
    colour += np.array([.003, -.006, .014]) * (1-y)**2
    colour += np.array([-.010, .000, .013]) * smooth(.58,.81,y)*(1.-smooth(.86,1.,y))
    # Distant blues are lighter and less electric; red-orange objects stay
    # distinct. Limit the change to cool records, away from the skin anchors.
    cool = smooth(.04,.36,b-r)*smooth(-.02,.14,b-g)*(1.-.58*smooth(.48,.65,b-r))
    colour *= 1. - .066*cool*(1.-blue)
    colour += np.array([.003,.010,-.011])*cool*(1.-blue)
    grey += .014*cool*(1.-blue)*4*y*(1.-y)
    colour -= (colour @ LUMA)[:, None]
    # Keep one out-of-range record from dragging all other channels toward
    # white (particularly yellow leaves against the sun). Smooth each extreme
    # only where there is enough chroma to approach a display boundary.
    # A 65-cube spans the film base between cells. Fade chromatic crossover
    # below the first useful dye step so the deepest greys stay monotone.
    base_amount = np.mean(cmy,axis=1,keepdims=True)
    toe = smooth(.11, .23, base_amount)
    base_scan = np.array([12., 10., 16.])/255 + .27*(base_amount-.105)
    scan = (grey + colour)*toe + base_scan*(1.-toe)
    if calibrated:
        scan = match_print(rgb,scan,y,warm,stock)
    width = .075 * smooth(.025, .23, np.ptp(colour, axis=1, keepdims=True)) + .002
    low = np.maximum(width-scan, 0.)
    high = np.maximum(scan-(1.-width), 0.)
    return scan + low**2/(width+low) - high**2/(width+high)


def grid(size):
    b,g,r = np.meshgrid(*[np.linspace(0.,1.,size)]*3, indexing='ij')
    return np.stack([r,g,b], -1).reshape(-1,3)


def paper_coord(density):
    # Same shaper as print.frag. Denser negatives need more samples near white.
    return 1 - np.sqrt(np.clip((2.05 - density) / 2., 0., 1.))


def bake(stock="daily"):
    neg = negative(grid(NEG_SIZE))
    cmy = 2.05 - 2. * (1.-grid(PAPER_SIZE))**2
    paper = np.vstack([paper_print(chunk,stock=stock) for chunk in np.array_split(cmy, 12)])
    for table in [neg, paper]:
        if not np.isfinite(table).all():
            raise ValueError('Invalid optical response')
    if neg.min() < .05 or neg.max() > 2.05 or paper.min() < 0 or paper.max() > 1:
        raise ValueError('Response outside the shader domain')
    return neg, paper


def packed(values):
    return np.column_stack([values, np.ones(len(values))]).astype('<f2')


def grain_field():
    # Four independent, zero-centred fields: a common exposure and three
    # residuals. No image data or scans are included. Signed range +/- 3.1 SD.
    field = np.random.default_rng(400).standard_normal((256,256,4))
    return np.rint(127.5 + 41.*field).clip(0,255).astype('u1')


if __name__ == '__main__':
    assets = Path(__file__).resolve().parents[1]/'app/src/main/assets'
    for stock, name in PRINTS.items():
        neg, paper = bake(stock)
        packed(paper).tofile(assets/f'{name}.rgb')
    packed(neg).tofile(assets/'negative.rgb')
    grain_field().tofile(assets/'grain.rgba')
