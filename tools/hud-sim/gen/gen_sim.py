import json
src=open('allcases.py').read().split("cases=[")[0]
exec(src)
def runv(cmds, sw={}):
    P,T,bar=run(['viewopt']+cmds, sw)
    out={}
    for hh,ps in P.items():
        k='pic' if hh in (5,6,7,8) else 'strip' if hh in (9,10) else None
        if not k: continue
        out.setdefault(k,[]).extend([[cc,[list(p) for p in pts]] for cc,pts in ps])
    return {'p':out.get('pic',[]),'s':out.get('strip',[]),'t':{str(k):v for k,v in T.items()},'bar':bar}
TURNS=[(2,'우회전'),(1,'좌회전'),(3,'직진'),(50,'오른쪽 비스듬히'),(49,'왼쪽 비스듬히'),(48,'오른쪽 급회전'),(47,'왼쪽 급회전'),
       (14,'오른쪽 갈림길'),(13,'왼쪽 갈림길'),(4,'유턴'),(8,'진출(오른쪽)'),(22,'진출(왼쪽)'),(9,'합류'),(30,'회전교차로'),(15,'페리')]
D={'turns':[[t,n] for t,n in TURNS],'pic':{},'cam':{},'sec':{},'lanes':{},'next':{},'misc':{}}
for t,n in TURNS:
    D['pic'][t]=runv([f'round {t} 1 0 0 Main 300'])['p']
    D['cam'][t]=runv([c17(37.5695,126.978,0,60),'clock 1200',f'round {t} 1 0 0 Main 900'])
    D['sec'][t]=runv(drive(105,1,f'round {t} 1 0 0 Main 900'))
for nl in range(1,9):
    for w in (1,2,3):
        D['lanes'][f'{nl}_{w}']=runv([f'round 2 1 {nl} {w} Main 150'])['s']
NT=[(1,'좌회전'),(2,'우회전'),(5,'직진'),(4,'유턴')]
NDS=['150m','300m','500m','850m','1.2km','2.6km','5.0km']
D['nturns']=[[t,n] for t,n in NT]; D['ndists']=NDS
for t,_ in NT:
    for s in NDS:
        D['next'][f'{t}_{s}']=runv([f'ntype {t} {s}','round 2 1 0 0 Main 300'])['s']
M=D['misc']
M['start']=runv(['round 11 0 0 0 Main 50'])
M['arrive']=runv(['round 12 9 0 0 Main 80'])
M['arriveL']=runv(['round 24 9 0 0 Main 80'])
M['arriveR']=runv(['round 25 9 0 0 Main 80'])
M['noroute']=runv(['msg 52 0 200d 2022 27b c '+('02'+'서울특별시\n동작구\n상도동\n상도로'.encode().hex()+'00'),c17(37.5,127.0,45,40),'clock 1300','songstep','offstep'])
M['noroute_cam']=runv([c17(37.5695,126.978,0,60),'clock 1200','offadas'])
M['noroute_sec']=runv(drive(95,1,'offadas'))
M['turn_off']=runv(['round 2 1 0 0 Main 300'],{'hud_turn_off':'1'})
json.dump(D,open('/tmp/artviz/sim.json','w'),ensure_ascii=False,separators=(',',':'))
import os; print(os.path.getsize('/tmp/artviz/sim.json'))
for k in ('start','arrive','noroute','noroute_cam','noroute_sec','turn_off'): print(k, len(M[k]['p']), len(M[k]['s']), M[k]['t'], M[k]['bar'])
print('cam2',D['cam'][2]['t'],D['cam'][2]['bar'],len(D['cam'][2]['p'])); print('sec2',D['sec'][2]['t'],D['sec'][2]['bar'])
print('pic counts',{t:len(v) for t,v in D['pic'].items()})
print('next',{k:len(v) for k,v in list(D['next'].items())[:5]})
