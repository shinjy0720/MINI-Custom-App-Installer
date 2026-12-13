#include "aa_to_rg.h"
#include <assert.h>
#include <string.h>
#include <stdio.h>
int main(void){
  aa_nav_t o; memset(&o,0,sizeof o);
  o.active=1;
  o.have_maneuver=1; o.maneuver_type=8;            /* TURN_NORMAL_RIGHT -> iAP2 2 */
  o.have_road_next=1; strcpy(o.road_next,"Hauptstr");
  o.have_road_cur=1; strcpy(o.road_cur,"A5");
  o.have_dist=1; o.dist_m=300; o.dist_unit=2; strcpy(o.dist_text,"0.3"); /* km */
  o.n_lanes=2; o.lane[0].n=1; o.lane[0].dir[0].shape=1; o.lane[0].dir[0].highlighted=0; /* straight, not take */
  o.lane[1].n=1; o.lane[1].dir[0].shape=5; o.lane[1].dir[0].highlighted=1;              /* normal right, take */
  char b[2048]; int k=aa_to_rg_text(&o,b,sizeof b);
  assert(k>0 && (size_t)k<sizeof b);
  printf("---- record ----\n%s----------------\n",b);
  assert(strstr(b,"@routeguidance"));
  assert(strstr(b,"route_state:n:1"));
  assert(strstr(b,"maneuver_state:n:1"));
  assert(strstr(b,"maneuver_type:n:2"));           /* NORMAL_RIGHT mapped */
  assert(strstr(b,"dist_to_maneuver:n:300"));
  assert(strstr(b,"dist_to_maneuver_units:n:0"));  /* km */
  assert(strstr(b,"dist_to_maneuver_string::0.3 km"));
  assert(strstr(b,"current_road::A5"));
  assert(strstr(b,"maneuver_road::Hauptstr"));
  assert(strstr(b,"source::androidauto"));
  assert(strstr(b,"lanes::0/1000/0;2/1000/60"));   /* lane0 not-take straight; lane1 take right(60) */
  /* a left turn maps to 1, slight-left to 49, uturn to 4, depart to 11, roundabout to 6, straight/unknown to 3, name change to 5 */
  { aa_nav_t x; memset(&x,0,sizeof x); x.have_maneuver=1;
    int map[][2]={{7,1},{5,49},{9,47},{11,4},{1,11},{25,13},{21,22},{32,7},{40,12},{41,24},{42,25},{2,5},{0,3},{36,3},{34,6},{37,15}};
    for(unsigned i=0;i<sizeof map/sizeof map[0];i++){ x.maneuver_type=map[i][0]; char t[512]; aa_to_rg_text(&x,t,sizeof t);
      char want[32]; snprintf(want,sizeof want,"maneuver_type:n:%d\n",map[i][1]); assert(strstr(t,want)); } }
  /* v0.5.14 roundabouts: counter-clockwise (KR) exit angle along travel -> real-world angle; clockwise mirrors (side 1) */
  { struct { int t, en, ea, want_t, want_a, side; } rb[] = {
      {35, 2, 270, 29, -90, 0},   /* ENTER_AND_EXIT_CCW, 2nd exit at 270 = 9 o'clock (left) */
      {45, 0, 330, 19, -150, 0},  /* nearly all the way round -> U-turn at roundabout */
      {45, 1, 30, 28, 150, 0},    /* 5 o'clock right */
      {45, 3, 150, 30, 30, 0},    /* 1 o'clock */
      {45, 4, 210, 31, -30, 0},   /* 11 o'clock */
      {45, 0, 300, 6, -120, 0},   /* no exit number: enter roundabout + angle */
      {43, 2, 90, 29, -90, 1},    /* clockwise (left-hand traffic): 90 along travel = left */
      {34, 0, 0, 6, 0, 0},        /* no angle */
    };
    for (unsigned i = 0; i < sizeof rb / sizeof rb[0]; i++) {
      aa_nav_t x; memset(&x,0,sizeof x); x.have_maneuver=1; x.maneuver_type=rb[i].t; x.exit_number=rb[i].en; x.exit_angle=rb[i].ea;
      x.have_next=1; x.next_type=rb[i].t; x.next_exit_number=rb[i].en; x.next_exit_angle=rb[i].ea;
      char t[1024], w[96]; aa_to_rg_text(&x,t,sizeof t);
      snprintf(w,sizeof w,"maneuver_type:n:%d\nmaneuver_exit_angle:n:%d\nmaneuver_driving_side:n:%d\n",rb[i].want_t,rb[i].want_a,rb[i].side);
      if (!strstr(t,w)) { printf("roundabout %u:\n%s", i, t); assert(0); }
      snprintf(w,sizeof w,"next_maneuver_type:n:%d\nnext_maneuver_exit_angle:n:%d\nnext_maneuver_driving_side:n:%d\n",rb[i].want_t,rb[i].want_a,rb[i].side);
      assert(strstr(t,w));
    } }
  /* next step + remaining distance + ETA */
  { aa_nav_t x; memset(&x,0,sizeof x); x.have_maneuver=1; x.maneuver_type=36;
    x.have_next=1; x.next_type=7; strcpy(x.road_next2,"Ring");
    x.have_rem=1; x.rem_unit=2; strcpy(x.rem_text,"4.3"); strcpy(x.eta_text,"15:07");
    char t2[1024]; aa_to_rg_text(&x,t2,sizeof t2); printf("%s",t2);
    assert(strstr(t2,"maneuver_type:n:3\n")); assert(strstr(t2,"next_maneuver_type:n:1\n")); assert(strstr(t2,"next_maneuver_road::Ring\n"));
    assert(strstr(t2,"distance_remaining_string::4.3 km\n")); assert(strstr(t2,"eta_string::15:07\n")); }
  printf("AA-TO-RG OK\n"); return 0;
}
