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
  /* a left turn maps to 1, slight-left to 49, uturn to 4, depart to 11, roundabout to 6, straight/unknown to 51 */
  { aa_nav_t x; memset(&x,0,sizeof x); x.have_maneuver=1;
    int map[][2]={{7,1},{5,49},{9,47},{11,4},{1,11},{25,13},{21,22},{32,6},{40,25},{2,51},{0,51},{34,6}};
    for(unsigned i=0;i<sizeof map/sizeof map[0];i++){ x.maneuver_type=map[i][0]; char t[512]; aa_to_rg_text(&x,t,sizeof t);
      char want[32]; snprintf(want,sizeof want,"maneuver_type:n:%d\n",map[i][1]); assert(strstr(t,want)); } }
  printf("AA-TO-RG OK\n"); return 0;
}
