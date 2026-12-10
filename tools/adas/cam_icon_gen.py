#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""단속카메라 아이콘(patch/hud_cam_icon.py 의 kBig/kSmall 배열) 만들기: python3 tools/adas/cam_icon_gen.py 로 C 배열 출력."""
import math
S=4
def R(x0,y0,x1,y1): return [(x0,y0),(x1,y0),(x1,y1),(x0,y1)]
def bar(x0,y0,x1,y1,t):  # 두께 t 인 막대(끝점 두 개)
    dx,dy=x1-x0,y1-y0; L=math.hypot(dx,dy); nx,ny=-dy/L*t/2,dx/L*t/2
    return [(x0+nx,y0+ny),(x1+nx,y1+ny),(x1-nx,y1-ny),(x0-nx,y0-ny)]
def icon(ray_t, segs):
    cx,cy,r=24,26.5,6.2
    wx0,wx1,wy0,wy1=cx-r,cx+r,cy-r,cy+r
    ps=[R(8,18,wx0,35),R(wx1,18,40,35),R(wx0,18,wx1,wy0),R(wx0,wy1,wx1,35)]   # 몸통(렌즈 자리 비움)
    for (kx,ky),a0 in (((wx1,wy0),-90),((wx0,wy0),180),((wx0,wy1),90),((wx1,wy1),0)):  # 네모 구석 → 원
        for s in range(segs):
            a=math.radians(a0+90*s/segs); b=math.radians(a0+90*(s+1)/segs)
            ps.append([(kx,ky),(cx+r*math.cos(a),cy+r*math.sin(a)),(cx+r*math.cos(b),cy+r*math.sin(b))])
    ps.append(R(18,10.5,30,15.5))                                               # 플래시
    ps+= [bar(24,0.5,24,9.5,ray_t),bar(17,10,11,4,ray_t),bar(31,10,37,4,ray_t),bar(16,14.5,8,12.5,ray_t),bar(32,14.5,40,12.5,ray_t)]  # 빛
    return ps
def arr(name,ps):
    pts=[];idx=[]
    for p in ps:
        idx+=[len(pts)//2,len(p)]
        for x,y in p: pts+=[round(x*S),round(y*S)]
    return "  static const s16 k%sPts[] = { %s };\n  static const u8 k%sIdx[] = { %s };\n"%(name,", ".join(map(str,pts)),name,", ".join(map(str,idx))), len(ps)


if __name__ == "__main__":
    ab, nb = arr("Big", icon(1.8, 3))
    as_, ns = arr("Small", icon(3.2, 2))
    print(ab + as_ + "// big %d, small %d polygons" % (nb, ns))
