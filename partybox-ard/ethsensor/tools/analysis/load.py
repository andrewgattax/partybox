# Analisi dei log di raw_logger.py (servono numpy, scipy, matplotlib). Uso: python basic.py [file.csv]
import csv, numpy as np
import os, sys
# CSV di tools/raw_logger.py: primo argomento, default il log del 7/12
F = sys.argv[1] if len(sys.argv) > 1 else os.path.join(os.path.dirname(__file__), "..", "..", "logs", "a2_raw_20261207_215436.csv")
t=[];v=[];ev=[]
for r in csv.DictReader(open(F)):
    if r["raw_mv"]=="": continue
    t.append(float(r["t_s"])); v.append(int(r["raw_mv"])); ev.append(r["events"])
t=np.array(t); v=np.array(v,dtype=float)
events=[(t[i],e) for i,e in enumerate(ev) if e for e in e.split(";")]
