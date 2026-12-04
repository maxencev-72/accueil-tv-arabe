import numpy as np, subprocess, json, sys
from scipy import ndimage as nd
SRC, OUT = sys.argv[1], sys.argv[2]
W, H = 960, 540
raw = subprocess.run(['ffmpeg','-v','error','-i',SRC,'-vf',f'scale={W}:{H},format=gray','-f','rawvideo','-'],capture_output=True,check=True).stdout
F = np.frombuffer(raw,np.uint8).reshape(-1,H,W).astype(np.float32)
P = json.load(open(OUT+'/pan.json')); cuts=P['cuts']; hzs=P['horizon']; N=len(F)
STEP=6
def shift(A,B):
    win=np.hanning(A.shape[0])[:,None]*np.hanning(A.shape[1])[None]
    fa,fb=np.fft.fft2((A-A.mean())*win),np.fft.fft2((B-B.mean())*win)
    R=fa*np.conj(fb);c=np.fft.ifft2(R/(np.abs(R)+1e-9)).real
    dy,dx=np.unravel_index(c.argmax(),c.shape)
    # sous-pixel (parabole)
    def sub(v0,v1,v2): d=v0-2*v1+v2; return 0 if d==0 else .5*(v0-v2)/d
    ox=sub(c[dy,(dx-1)%c.shape[1]],c[dy,dx],c[dy,(dx+1)%c.shape[1]])
    oy=sub(c[(dy-1)%c.shape[0],dx],c[dy,dx],c[(dy+1)%c.shape[0],dx])
    dx=dx-c.shape[1] if dx>c.shape[1]//2 else dx; dy=dy-c.shape[0] if dy>c.shape[0]//2 else dy
    return dx+ox,dy+oy
pan=np.zeros((N,2))
for a,b in zip(cuts[:-1],cuts[1:]):
    ks=list(range(a,b,STEP));
    if ks[-1]!=b-1: ks.append(b-1)
    acc=[np.zeros(2)]
    for k0,k1 in zip(ks[:-1],ks[1:]):
        y0=int(np.clip(np.median(hzs[k1])/2,10,H-70))
        dx,dy=shift(F[k0,y0:y0+60],F[k1,y0:y0+60])
        acc.append(acc[-1]+np.array([-dx,-dy])*2)
    acc=np.array(acc)
    pan[a:b,0]=np.interp(np.arange(a,b),ks,acc[:,0]);pan[a:b,1]=np.interp(np.arange(a,b),ks,acc[:,1])
    pan[a:b]=nd.gaussian_filter1d(pan[a:b],4,axis=0,mode='nearest')
    print('plan',a,b,'pan x %.0f→%.0f  y %.0f→%.0f'%(pan[a,0],pan[b-1,0],pan[a,1],pan[b-1,1]))
P['pan']=pan.round(1).tolist();json.dump(P,open(OUT+'/pan.json','w'))
