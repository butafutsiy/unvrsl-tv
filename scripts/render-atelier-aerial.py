"""Reproduce the original still, in-house landscape. No internet, photos, or runtime shader."""
from pathlib import Path
import numpy as np
from scipy.ndimage import map_coordinates
from PIL import Image
w,h=1280,720
x=np.linspace(-1,1,w); y=np.linspace(0,1,h)[:,None]
rng=np.random.default_rng(202612)
def fract(x,z):
    total=0.
    for scale,amp in ((1.2,.53),(3,.24),(7,.13),(16,.06),(38,.028),(88,.012)):
        field=rng.random((93,173))
        total+=amp*map_coordinates(field,[np.mod(z*scale,85)+3,np.mod(x*scale,165)+3],order=1,mode='wrap')
    return total
# Ray cast the shape of the terrain from front to back. Ridge lines, folded slopes, dawn haze.
# Columns share the same world, unlike independently overlaid ridge silhouettes.
tex=rng.random((384,384));X=np.tile(x,(560,1));Z=np.tile(np.geomspace(.9,18,560)[:,None],(1,w))
wx=X*Z*.84+6; wz=Z+1.6
def field(x,z):
    q=np.zeros_like(x)
    for k,amp in [(1,.54),(2.3,.24),(5.6,.12),(12,.06),(27,.028),(57,.012),(117,.006)]:
        v=map_coordinates(tex,[np.mod(z*k+86,380),np.mod(x*k+110,380)],order=1,mode='wrap')
        q+=amp*(1-np.abs(2*v-1))
    return q
ht=field(wx,wz)*1.69+.38*np.sin(wx*.97+wz*.77)+.25*np.sin(wx*1.6-wz*.7)
top=(.36+(2.75-ht)*1.3/Z+.105*np.cos(wx*.72-wz*.39)/Z)*h
dz,dx=np.gradient(ht); dx=dx/(np.gradient(wx,axis=1)+.0001); dz=dz/(np.gradient(wz,axis=0)+.0001)
light=np.clip((-.58*dx-.2*dz+.7)/np.sqrt(1+dx*dx+dz*dz),-.8,1)
gx=np.exp(-((x-.48)/.7)**2); skyTop=np.array([21,37,59]);skyEnd=np.array([171,184,184])
sky=skyTop[None,None,:]+(skyEnd-skyTop)[None,None,:]*np.clip(y/.60,0,1)[:,:,None]**.9+np.zeros((1,w,1))
sky+=23*gx[None,:,None]*np.exp(-((y-.42)/.24)**2)[:,:,None]*np.array([1.2,.63,.1])
# Each projected face spans the depth between adjacent samples. Farther faces are painted first.
image=sky.copy(); cols=np.arange(w); prev=np.full(w,h)
for i in range(len(Z)):
 absZ=Z[i,0]; t=np.clip((absZ-1)/14,0,1)**.70
 near=np.array([13,32,49]);far=np.array([141,158,168]);c=near+(far-near)*t
 hit=(np.maximum(0,light[i])**1.25)[:,None]*np.array([48,47,45])*(1-.5*t)
 col=c+hit+(gx*5)[:,None]*np.array([1,.6,.35])
 ceiling=prev.astype(int)
 a=np.clip(np.floor(top[i]).astype(int),0,h);b=np.minimum(h,ceiling)
 # vectorized by span, with a sentinel; small faces have no fill
 depth=np.maximum(b-a,0)
 for j in range(int(depth.max(initial=0))):
    mask=depth>j;image[a[mask]+j,cols[mask]]=col[mask]
 prev=np.minimum(prev,top[i])
# Black-point anchoring on the left allows titles without a floating card.
v=(np.clip((x+1)*.52,0,1)**.87)[None,:]
image*= (.37+.64*v*(1-.14*y))[:,:,None]
image+=rng.normal(0,.63,(h,w))[:,:,None]
out=Path(__file__).resolve().parents[1]/'app/src/main/res/drawable-nodpi/atelier_aerial.webp'
Image.fromarray(np.uint8(np.clip(image,0,255))).save(out,quality=87,method=6)
