import sys; sys.path.insert(0,__import__("os").path.dirname(__file__))
from load import *
import matplotlib; matplotlib.use("Agg"); import matplotlib.pyplot as plt
import os
OUT=os.path.join(os.path.dirname(__file__),"..","..","logs","analysis","")
os.makedirs(OUT,exist_ok=True)
col={"blowing":"#d62728","fresh":"#1f77b4"}
def shade(ax):
    st=None
    for te,n in events:
        if n.startswith("start"): st=te
        else:
            k=n.replace("end_",""); ax.axvspan(st,te,color=col[k],alpha=0.25,lw=0)
m10=np.convolve(v,np.ones(10)/10,'same')
fig,ax=plt.subplots(figsize=(15,5))
ax.plot(t,v,lw=0.4,color="0.6",label="raw (10 Hz)")
ax.plot(t,m10,lw=1,color="k",label="1 s mean")
shade(ax)
for x in [198.8,229.6,1503.3,1513.1,1774.8,2040.0]: ax.axvline(x,color="orange",ls="--",lw=1)
ax.set_xlabel("t (s)"); ax.set_ylabel("mV"); ax.set_title("A2 raw log: red = blowing, blue = fresh air, orange dashed = abrupt steps (<1 s)")
ax.legend(loc="upper left"); fig.tight_layout(); fig.savefig(OUT+"overview.png",dpi=110)
fig,axs=plt.subplots(3,3,figsize=(15,10)); axs=axs.ravel()
st=None; i=0
for te,n in events:
    if n.startswith("start"): st=(te,n); continue
    a,b=st[0],te; k=n.replace("end_","")
    s=(t>a-30)&(t<b+60); ax=axs[i]; i+=1
    ax.plot(t[s]-a,v[s],lw=0.5,color="0.6"); ax.plot(t[s]-a,m10[s],color="k",lw=1)
    ax.axvspan(0,b-a,color=col[k],alpha=0.25); ax.set_title(f"{k} @ {a:.0f}s"); ax.set_xlabel("s from start")
for x in [1503.3,2040.0]:
    s=(t>x-30)&(t<x+60); ax=axs[i]; i+=1
    ax.plot(t[s]-x,v[s],lw=0.5,color="0.6"); ax.plot(t[s]-x,m10[s],color="k",lw=1)
    ax.axvline(0,color="orange",ls="--"); ax.set_title(f"NO event: step @ {x:.0f}s"); ax.set_xlabel("s from step")
fig.tight_layout(); fig.savefig(OUT+"events.png",dpi=100)
