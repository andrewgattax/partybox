import sys, datetime as dt; sys.path.insert(0,__import__("os").path.dirname(__file__))
from load import *
def replay(start, label):
    i0=np.searchsorted(t,start)
    base=np.mean(v[max(0,i0-216):i0-200]) # 16 campioni ~20 s prima (linea di base periodica)
    thr=base+150; win=[]; above=None; mx=0
    for i in range(i0, len(v)):
        if t[i]-start>=30: return f"{label:22s} base {base:5.0f} soglia {thr:5.0f}: TIMEOUT (nessun soffio di 3 s)"
        win.append(v[i]); win=win[-8:]; avg=np.mean(win)
        if avg>thr:
            if above is None: above=t[i]; mx=avg
            mx=max(mx,avg)
            if t[i]-above>=3: return f"{label:22s} base {base:5.0f} soglia {thr:5.0f}: PUBBLICA {mx:5.0f} mV (delta {mx-base:+.0f}) dopo {t[i]-start:4.1f} s"
        else: above=None
    return label+" fine dati"
st=None
for te,n in events:
    if n.startswith("start"): st=(te,n); continue
    print(replay(st[0], f"{st[1]} @{st[0]:.0f}s"))
for x in [1495, 2032]:
    print(replay(x, f"nessun evento @{x}s"))
t0=dt.datetime.fromisoformat("2026-12-07T21:54:38.335")-dt.timedelta(seconds=2.271)
for x in [150,198.8,229.6,1050,1078,1503.3,2040.0,2128]:
    print(f"t={x:7.1f} s -> {(t0+dt.timedelta(seconds=x)):%H:%M:%S}")
