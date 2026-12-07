import sys; sys.path.insert(0,__import__("os").path.dirname(__file__))
from load import *
dt=np.diff(t)
print("N",len(v),"durata %.1f s"%(t[-1]-t[0]))
print("dt: median %.4f mean %.4f min %.3f max %.3f, >0.15: %d"%(np.median(dt),dt.mean(),dt.min(),dt.max(),(dt>0.15).sum()))
gaps=np.where(dt>0.15)[0]
for g in gaps[:10]: print("  gap at t=%.1f: %.2f s"%(t[g],dt[g]))
print("values: min %d max %d mean %.1f median %.1f std %.1f"%(v.min(),v.max(),v.mean(),np.median(v),v.std()))
q=np.diff(np.unique(v)); print("unique values",len(np.unique(v)),"min step between distinct values",q.min() if len(q) else None)
print("quantum 3300/4095 = %.3f mV"%(3300/4095))
# per-minute stats
for m in range(0,int(t[-1]//60)+1):
    s=(t>=m*60)&(t<(m+1)*60)
    if s.sum()==0: continue
    x=v[s]
    print("min %2d: n %4d  mean %7.1f  med %7.1f  std %6.1f  p5 %6.0f p95 %6.0f  min %5.0f max %5.0f"%(m,s.sum(),x.mean(),np.median(x),x.std(),np.percentile(x,5),np.percentile(x,95),x.min(),x.max()))
print("events:"); [print("  %.1f %s"%e) for e in events]
