import sys; sys.path.insert(0,__import__("os").path.dirname(__file__))
from load import *
from scipy import signal, optimize
for a,b in [(600,1000),(1200,1450),(1880,2030)]:
    s=(t>=a)&(t<b); x=v[s]; tt=t[s]
    p=np.polyfit(tt,x,2); r=x-np.polyval(p,tt)
    d=np.diff(x)
    ac=[np.corrcoef(r[:-k],r[k:])[0,1] for k in (1,2,5,10)]
    m8=np.convolve(r,np.ones(8)/8,'valid')
    print(f"[{a}-{b}s] trend {np.polyval(p,a):.0f}->{np.polyval(p,b):.0f} mV ({(np.polyval(p,b)-np.polyval(p,a))/(b-a)*60:+.1f} mV/min); "
          f"residual std {r.std():.1f}, MAD*1.48 {1.4826*np.median(np.abs(r-np.median(r))):.1f}; diff std {d.std():.1f}; "
          f"autocorr lag1,2,5,10 = {', '.join(f'{c:.2f}' for c in ac)}; std after 8-mean {m8.std():.1f}; "
          f"|res|>4σ: {(np.abs(r)>4*r.std()).sum()} of {len(r)}")
    f,P=signal.welch(r,fs=10,nperseg=1024)
    top=np.argsort(P[1:])[-3:][::-1]+1
    print("   PSD peaks (Hz):", ", ".join(f"{f[i]:.3f}" for i in top), "  low/high band power ratio %.1f"%(P[f<0.5].mean()/P[f>2].mean()))
# decay after blow 1090.8
s=(t>1094)&(t<1500); tt=t[s]-1094; x=v[s]
fun=lambda tt,A,tau,C: A*np.exp(-tt/tau)+C
(A,tau,C),_=optimize.curve_fit(fun,tt,x,p0=(600,100,250))
r=x-fun(tt,A,tau,C)
print(f"decay after 1090 blow: A={A:.0f} mV tau={tau:.0f} s asymptote={C:.0f} mV, residual std {r.std():.1f}")
s=(t>1520)&(t<1770); tt=t[s]; x=v[s]; p=np.polyfit(tt,x,1)
print(f"plateau 1520-1770 s: slope {p[0]*60:+.1f} mV/min (rising)")
s=(t>2045)&(t<2128); tt=t[s]; x=v[s]; p=np.polyfit(tt,x,1)
print(f"plateau 2045-2128 s: slope {p[0]*60:+.1f} mV/min")
# blow vs fresh amplitudes: peak of 1s median in [start-2, end+30] minus median of [start-20,start-5]
def med(a,b): s=(t>=a)&(t<b); return np.median(v[s])
pairs=[]; st=None
for te,n in events:
    if n.startswith("start"): st=(te,n)
    else: pairs.append((st[0],te,st[1].replace("start_","")))
for a,b,k in pairs:
    base=med(a-20,a-5)
    meds=[med(x,x+1) for x in np.arange(a-2,b+30,0.5)]
    mn=[med(x,x+1) for x in np.arange(a-2,b+30,0.5)]
    print(f"{k:8s} {a:7.1f}-{b:7.1f} ({b-a:.1f}s): baseline {base:6.0f}, max {max(meds):6.0f} ({max(meds)-base:+5.0f}), min {min(mn):6.0f} ({min(mn)-base:+5.0f})")
