# Schedario's folder materials, rendered once and shipped as pictures. Everything here is made from noise and geometry.
import numpy as np
from scipy.ndimage import gaussian_filter as G, map_coordinates as MC
from scipy.spatial import cKDTree
from PIL import Image
W,H=720,630
Y,X=np.mgrid[0:H,0:W].astype(float);U=X/W;V=Y/W
def rnd(s):return np.random.default_rng(s)
def n(s,sig):
    a=G(rnd(s).standard_normal((H,W)),sig,mode='wrap');return a/a.std()
def fbm(s,sig,o=4):
    return sum(n(s+i,sig/2**i)*.5**i for i in range(o))/1.6
def ss(a,b,x):t=np.clip((x-a)/(b-a),0,1);return t*t*(3-2*t)
def ramp(t,cs):
    t=np.clip(t,0,1)*(len(cs)-1);i=np.minimum(t.astype(int),len(cs)-2);f=(t-i)[...,None];c=np.array(cs,float);return c[i]*(1-f)+c[i+1]*f
def light(h,k=1.,lx=-.5,ly=-.75,lz=.62,p=26):
    gy,gx=np.gradient(h);nx,ny,nz=-gx*k,-gy*k,np.ones_like(h);l=np.sqrt(nx**2+ny**2+nz**2);nx/=l;ny/=l;nz/=l
    m=(lx*lx+ly*ly+lz*lz)**.5;lx,ly,lz=lx/m,ly/m,lz/m;d=np.clip(nx*lx+ny*ly+nz*lz,0,1);hz=(lz+1);q=(lx*lx+ly*ly+hz*hz)**.5;s=np.clip((nx*lx+ny*ly+nz*hz)/q,0,1)**p;return d,s
def save(name,im,sat=.90,top=222.,soft=.20,deep=1.14,k=.97):
    # Quietened (Mechack, 2 Jan 2027): one smoked light over them all. The finest detail is softened, colour held back a
    # little, the shade deepened and the brightest parts rolled off, so a folder sits in the dark ground as the rest of the family does
    im=np.clip(im,0,255);im=im*(1-soft)+np.stack([G(im[...,i],4) for i in range(3)],-1)*soft
    l=(im@np.array([.30,.59,.11]))[...,None];im=np.clip(l*(1-sat)+im*sat,0,None);l=(im@np.array([.30,.59,.11]))[...,None]+1e-3
    t=(l/255)**deep*255*k;t=np.where(t>top*.6,top*.6+top*.4*np.tanh((t-top*.6)/(top*.4)),t);im=im*(t/l)
    im=np.clip(im,0,255).astype('uint8');Image.fromarray(im).save(f'app/src/main/res/drawable-nodpi/skin_{name}.webp',quality=84,method=6)
def silk(name,seed,cs,thread,ang=.6,folds=((-.34,.16,.4),(.02,.2,1.7),(.3,.15,3.1),(.62,.18,4.4)),fall=.36,threads=1.,sh=.5):
    # long folds laid one over another, each lit along its lip and falling into shade, with a few fine threads running with it
    g=rnd(seed);a=(U-.5)*np.cos(ang)+(V-.44)*np.sin(ang);b=-(U-.5)*np.sin(ang)+(V-.44)*np.cos(ang)+.5
    im=np.zeros((H,W,3))+np.array(cs[1],float)*.7
    for k,(o,am,ph) in enumerate(folds):
        c=o+am*np.sin(a*3.0+ph)+.05*np.sin(a*6.3+ph*2.1);dd=(b-c);m=ss(-.0016,.0016,dd);s_=G(m,24);im*=(1-sh*np.clip(np.roll(s_,-20,0),0,1)*(1-m))[...,None]
        u=np.clip(dd,0,None);t=.80*np.exp(-u/fall)+.10*np.sin(u*9-a*2.2+ph)+.10*np.sin(a*2.4+ph*1.3)*np.exp(-u*2)-.02;c_=ramp(t,cs)
        flow=u*1.0+.10*np.sin(a*3.4+ph+u*3.5);tr=np.zeros_like(u)
        for q in range(16):
            p=g.random()*.75;w=.0011+.0010*g.random();x0=g.random()*1.5-.75;ln=.2+.45*g.random();al=.25+.75*g.random();f=flow+(.05+.05*g.random())*np.sin(a*(1.5+2.5*g.random())+g.random()*6)
            tr+=al*np.exp(-((f-p)/w)**2)*np.exp(-((a-x0)/ln)**2)
        c_+=(np.clip(tr,0,1)*(.25+.75*t.clip(0,1))*threads)[...,None]*np.array(thread)*.16
        c_+=np.exp(-(u/.0036)**2)[...,None]*np.array(thread)*.58+np.exp(-u/.04)[...,None]*np.array(thread)*.09
        im=im*(1-m[...,None])+c_*m[...,None]
    im*=(1+.018*n(seed+50,.8))[...,None];save(name,im)
# photos: leaves laid over one another
def leaf(im,cx,cy,ang,L,wd,cs,seed,bend=.0,sh=.55):
    x=(X-cx)*np.cos(ang)+(Y-cy)*np.sin(ang);y=-(X-cx)*np.sin(ang)+(Y-cy)*np.cos(ang);u=x/L;y=y-np.sin(np.clip(u,0,1)*np.pi)*bend*L;uu=np.clip(u,1e-4,1)
    half=wd*L*np.sin(np.pi*uu**.72)**.86;half=np.maximum(half,1e-3);v=y/half;ed=(1-np.abs(v))*half
    m=ss(-.6,1.4,ed)*((u>0)&(u<1));shd=G(m,17);shd=np.roll(np.roll(shd,15,0),9,1);im*=(1-sh*shd*(1-m))[...,None]
    r=np.abs(v);q=(u*L/ (L*.074))-r*2.55-r*r*.5;fr=(q%1);dv=np.minimum(fr,1-fr);vein=np.exp(-(dv/.045)**2);mid=np.exp(-(y/2.8)**2)*(1.15-u*.6)
    q2=v*13+np.sin(q*2*np.pi)*.3;d2=np.abs((q2%1)-.5);net=np.exp(-((.5-d2)/.09)**2)*.3
    puff=np.sin(np.pi*fr)**.7*3.2*(1-r**2)+(1-r**2)*22-mid*9;d,s=light(G(puff,1.2),.42)
    t=.05+.68*d**1.7+.14*np.where(v>0,-.55,.55)*(1-r)+.05*n(seed,30);c=ramp(t,cs);c+=((vein*.24+net*.03)*(1-r*.35))[...,None]*np.array([150,190,120])*.5+mid[...,None]*np.array([205,225,160])*.55+s[...,None]*np.array([190,230,190])*.2
    c+=np.exp(-(ed/1.8)**2)[...,None]*np.array([150,200,140])*.4;im[:]=im*(1-m[...,None])+c*m[...,None]
gr=[(3,14,9),(8,40,24),(24,84,48),(66,134,78),(140,190,120)];gr2=[(3,16,13),(9,46,36),(26,92,68),(72,142,104),(150,200,150)]
im=np.zeros((H,W,3))+np.array([5,18,12]);leaf(im,-60,60,.32,700,.23,gr2,1,.05);leaf(im,770,-10,2.45,760,.21,gr,2,-.06);leaf(im,-120,430,-.25,760,.19,gr,3,.08);leaf(im,800,560,3.52,720,.24,gr2,4,.05);leaf(im,150,720,-1.02,860,.2,gr,5,-.05)
im*=(1.12-.5*ss(.45,1.,np.hypot(U-.45,V-.36)))[...,None];save('photos',im)
silk('music',21,[(26,9,4),(84,34,14),(150,68,30),(204,112,58),(246,178,116)],[255,214,140],ang=-.5)
silk('downloads',47,[(3,18,24),(9,50,62),(22,92,108),(58,142,156),(150,208,212)],[196,240,240],ang=.55,folds=((-.3,.2,2.2),(.06,.17,.2),(.4,.2,3.6),(.72,.14,1.2)))
silk('archives',73,[(24,15,8),(68,47,28),(118,87,55),(166,131,90),(222,194,150)],[255,226,176],ang=-1.05,folds=((-.2,.12,1.),(.2,.18,2.9),(.55,.14,.1)))
silk('screenshots',88,[(14,20,27),(38,53,68),(74,95,115),(122,144,163),(196,214,226)],[226,240,255],ang=.25,folds=((-.3,.1,.6),(.16,.15,2.4),(.55,.12,4.6)))
silk('system',95,[(8,10,11),(26,31,33),(56,63,66),(98,107,110),(168,178,178)],[220,230,230],ang=-.3,folds=((-.3,.16,1.6),(.12,.13,3.8),(.5,.17,.8)))
# documents: sheets of paper, curling
im=np.zeros((H,W,3))+np.array([70,60,45]);fib=np.zeros((H,W))
for i,a in enumerate((.2,1.1,2.2,-.5)):fib+=np.abs(G(rnd(200+i).standard_normal((H,W)),(1.0,7) if i%2 else (6,1.0)))*2.2
fib=(fib-fib.mean())/fib.std()
for i,(o,am,ph,sl) in enumerate([(.02,.05,.3,.20),(.2,.07,1.4,-.12),(.36,.06,2.6,.26),(.54,.08,.2,-.2),(.70,.06,3.5,.18)]):
    e=o+am*np.sin(U*4.1+ph)+sl*(U-.5);dd=(V-e)*W;m=ss(-.8,.8,dd);s_=G(m,20);im*=(1-.5*np.clip(np.roll(s_,-16,0),0,1)*(1-m))[...,None]
    cu=np.exp(-np.clip(dd,0,None)/46);h=cu*26+np.sin((U*1.7+V*.8+i)*4)*10+fib*.22;d,s=light(G(h,1),.5);t=.3+.58*d+.025*fib-.05*i*.3
    c=ramp(t,[(66,57,43),(118,104,80),(164,148,118),(202,186,152),(234,222,192)]);c+=np.exp(-(dd/1.6)**2)[...,None]*50
    if i in(1,3):
        q=dd/15.;ln=np.exp(-(((q%1)-.5)/.055)**2)*(q>2.4)*(np.sin(X*.09+np.floor(q)*2.4)+np.sin(X*.31+np.floor(q)*5)>-.75);c-=ln[...,None]*0
    im=im*(1-m[...,None])+c*m[...,None]
save('documents',im*(1.05-.35*ss(.5,1.1,np.hypot(U-.4,V-.3)))[...,None])
# apps: amethyst, cut: broad planes laid over one another at an angle, each lit along its edge
cs=[(16,11,25),(44,33,64),(84,66,112),(134,112,164),(204,186,226)];im=ramp(.16+.22*V+.10*U,cs)
for o,an,l,fa in ((-.16,-.95,.50,.60),(.10,.42,.62,.42),(.34,-.52,.56,.50),(.50,.98,.60,.36),(.66,-.20,.52,.55)):
    a=(U-.5)*np.cos(an)+(V-.44)*np.sin(an);b=-(U-.5)*np.sin(an)+(V-.44)*np.cos(an)+.44;dd=(b-o)*W;m=ss(-.8,.8,dd);s_=G(m,24);im*=(1-.50*np.clip(np.roll(s_,-18,0),0,1)*(1-m))[...,None]
    u=np.clip(dd,0,None)/W;t=l*np.exp(-u/fa)*(.82+.30*np.cos(a*3+o*9))+.012*fbm(310+int(o*50),60);c=ramp(t,cs);c+=np.exp(-(dd/2.2)**2)[...,None]*np.array([214,200,236])*.50+np.exp(-u/.03)[...,None]*np.array([190,170,220])*.08;im=im*(1-m[...,None])+c*m[...,None]
save('apps',im)
# films: a reel, turned metal
cx,cy,R=W*.5,H*.56,W*.40;x,y=X-cx,Y-cy;r=np.hypot(x,y);th=np.arctan2(y,x)+.3
def hole(rr,a0,rad,k_):return np.min([np.hypot(x-rr*np.cos(a0+i*2*np.pi/k_-.3),y-rr*np.sin(a0+i*2*np.pi/k_-.3))-rad for i in range(k_)],0)
disc=r-R;hs=np.minimum(hole(R*.56,.2,R*.205,5),r-R*.075);hs=np.minimum(hs,hole(R*.25,.83,R*.05,5));sd=np.maximum(disc,-hs)
bg=ramp(.18+.5*ss(-1,1.4,fbm(401,80))+.2*(1-V*1.1),[(10,16,20),(34,50,60),(82,106,120),(150,174,186)]);dg=(U*1.1-V);bg+=np.exp(-((dg-.2)/.05)**2)[...,None]*34+np.exp(-((dg-.62)/.016)**2)[...,None]*46
film=np.where((r<R*.93)&(r>R*.30),1.,0.);rings=np.sin(r*1.45)*.5+.5;fc=ramp(.1+.25*rings+.42*np.abs(np.cos(th*1.0-.9))**6,[(8,6,5),(40,27,16),(104,70,36),(210,158,92)])
im=bg*(1-.62*np.clip(G((r<R*1.03).astype(float),16),0,1))[...,None];im=np.where((film>0)[...,None],fc,im)
m=ss(.8,-.8,sd);h=np.clip(-sd,0,9)*1.5;d,s=light(G(h,1.1),.8,p=18);an=np.abs(np.cos(th*1.-.95))**5*.62+np.abs(np.cos(th-2.35))**9*.26;br=G(rnd(8).standard_normal((H,W)),.6);pr=MC(br,[np.clip(r*1.2,0,H-1),np.full_like(r,40.)+0*r],order=1);pr/=pr.std()
c=ramp(.2+.34*d+an+.035*pr,[(20,15,10),(56,44,29),(102,81,53),(152,124,82),(226,198,150)]);c+=s[...,None]*np.array([255,232,190])*.34+np.exp(-((disc+7)/2.2)**2)[...,None]*30
sh=G(m,8);sh=np.roll(np.roll(sh,8,0),6,1);im*=(1-.55*sh*(1-m))[...,None];im=im*(1-m[...,None])+c*m[...,None];save('films',im)
