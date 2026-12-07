import sys; sys.path.insert(0,__import__("os").path.dirname(__file__))
from load import *
def med(a,b):
    s=(t>=a)&(t<b); return np.median(v[s]) if s.any() else np.nan
for te,name in events:
    row=[]
    for k in range(-20,61,2):
        row.append("%5.0f"%med(te+k,te+k+2))
    print("%7.1f %-14s"%(te,name))
    print("   s:"+"".join("%5d"%k for k in range(-20,61,2)))
    print("  mV:"+"".join(row))
