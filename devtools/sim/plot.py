import sys, matplotlib
matplotlib.use('Agg')
import matplotlib.pyplot as plt
names=sys.argv[1:]
fig,axs=plt.subplots(1,len(names),figsize=(7*len(names),7))
if len(names)==1: axs=[axs]
for ax,n in zip(axs,names):
    road=[l.strip().split(',') for l in open(f'build/sim/{n}_road.csv')]
    hw=float([r for r in road if r[0]=='hw'][0][1])
    pts=[(float(a),float(b)) for a,b,*_ in [r for r in road if r[0] not in('hw','g')]]
    ax.plot([p[0] for p in pts]+[pts[0][0]],[p[1] for p in pts]+[pts[0][1]],color='#bbb',lw=hw*2*72/ (max(p[0] for p in pts)-min(p[0] for p in pts)+60)*7*0.8, solid_capstyle='round')
    L=[list(map(float,l.split(','))) for l in open(f'build/sim/{n}_line.csv')]
    ax.plot([r[0]+r[2]*r[4] for r in L],[r[1]+r[3]*r[4] for r in L],'k-',lw=0.6)
    ax.plot([r[0]-r[2]*r[5] for r in L],[r[1]-r[3]*r[5] for r in L],'k-',lw=0.6)
    ax.plot([r[6] for r in L],[r[7] for r in L],'r-',lw=1.2)
    try:
        D=[list(map(float,l.split(','))) for l in open(f'build/sim/{n}_drive.csv')]
        ax.plot([r[0] for r in D],[r[1] for r in D],'b-',lw=0.7)
    except FileNotFoundError: pass
    for r in road:
        if r[0]=='g': ax.plot([float(r[1]),float(r[3])],[float(r[2]),float(r[4])],'g-',lw=2)
    ax.set_aspect('equal'); ax.invert_yaxis(); ax.set_title(n)
plt.tight_layout(); plt.savefig('build/sim/lines.png',dpi=110)
