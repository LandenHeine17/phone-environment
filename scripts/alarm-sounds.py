# Makes the built-in alarm sounds (app/src/main/res/raw) from sine waves. Each loops without a click. Usage: alarm-sounds.py app/src/main/res/raw
import numpy as np, subprocess, sys
SR=44100
def note(f,dur,amp=1,partials=((1,1),),decay=4,attack=.004):
    t=np.arange(int(SR*dur))/SR
    s=sum(a*np.sin(2*np.pi*f*p*t)*np.exp(-t*decay*(1+.6*(p-1))) for p,a in partials)
    s*=np.minimum(1,t/attack); s*=np.minimum(1,(dur-t)/.02); return s*amp
def mix(total,events):
    n=int(SR*total); x=np.zeros(n)
    for at,s in events:
        i=int(at*SR); idx=(i+np.arange(len(s)))%n; np.add.at(x,idx,s)   # tails wrap round, so the loop is seamless
    return x
def hz(m): return 440*2**((m-69)/12)
bell=((1,1),(2.0,.55),(3.01,.3),(4.2,.18),(5.4,.1)); mar=((1,1),(3.93,.35),(9.2,.08))
def save(name,x,level=.89,drive=1.0):
    x=np.tanh(x/np.max(np.abs(x))*drive)/np.tanh(drive)*level
    raw=(x*32767).astype('<i2').tobytes()
    subprocess.run(['ffmpeg','-y','-loglevel','error','-f','s16le','-ar',str(SR),'-ac','1','-i','-','-c:a','libvorbis','-q:a','4','-metadata','ANDROID_LOOP=true',sys.argv[1]+f'/alarm_{name}.ogg'],input=raw,check=True)
# Daybreak: a climbing arpeggio over a soft pulse, then a bright answer
ev=[]
for bar,root in enumerate((60,65,57,67)):
    for i,st in enumerate((0,4 if root!=57 else 3,7,12,16 if root!=57 else 15,19)): ev.append((bar*2+i*.2,note(hz(root+12+st),1.6,.8,bell,3.2)))
    for k in (1.4,1.6): ev.append((bar*2+k,note(hz(root+36),.9,.6,bell,4)))
    for k in range(4): ev.append((bar*2+k*.5,note(hz(root),.45,.45,((1,1),(2,.5),(3,.25)),5)))
save('daybreak',mix(8,ev),drive=1.6)
pat=[0,None,7,None,12,7,None,4, 0,None,9,None,12,9,16,None]
ev=[(i*.15+b*2.4,note(hz(72+p+(0,-3,-5,2)[b]),.6,1 if i%4==0 else .8,mar,7)) for b in range(4) for i,p in enumerate(pat) if p is not None]
save('marimba',mix(9.6,ev),drive=1.8)
ev=[]
for b,(notes) in enumerate(((76,79,84),(74,79,83),(72,76,81),(71,74,79))):
    for i,m in enumerate(notes): ev.append((b*3+i*.45,note(hz(m),3.2,.7,bell,1.6,.01)))
save('chimes',mix(12,ev))
ev=[(s+k*.14,note(2000,.085,1,((1,1),(2,.25),(3,.3)),0.1,.002)) for s in (0,1.0) for k in range(4)]
save('digital',mix(2,ev),drive=2.2)
t=np.arange(SR*2)/SR; f=700+500*(1-np.cos(2*np.pi*t*2))/2; ph=2*np.pi*np.cumsum(f)/SR; ph*= (round(ph[-1]/(2*np.pi))*2*np.pi)/ph[-1]
save('siren',np.sin(ph)+.5*np.sin(2*ph)+.33*np.sin(3*ph),drive=2.5)
