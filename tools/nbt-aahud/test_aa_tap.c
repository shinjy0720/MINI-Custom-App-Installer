/* Host test for aa_tap.h: synthesize recv()+SSL_read() streams and assert channel-10 nav is recovered. */
#include "aa_tap.h"
#include <assert.h>
#include <stdio.h>
#include <string.h>

/* -- protobuf encoder (same as test_aa_nav) -- */
typedef struct { uint8_t b[512]; size_t n; } buf;
static void vput(buf* o, uint64_t v){ do{ uint8_t c=v&0x7f; v>>=7; if(v)c|=0x80; o->b[o->n++]=c; }while(v); }
static void key(buf* o,int f,int w){ vput(o,((uint64_t)f<<3)|(uint64_t)w); }
static void vfield(buf* o,int f,uint64_t v){ key(o,f,0); vput(o,v); }
static void ld(buf* o,int f,const uint8_t* s,size_t n){ key(o,f,2); vput(o,n); memcpy(o->b+o->n,s,n); o->n+=n; }
static void sfield(buf* o,int f,const char* s){ ld(o,f,(const uint8_t*)s,strlen(s)); }

/* a channel-10 message = 2-byte BE id + protobuf body */
static void msg_status(buf* m,int status){ m->n=0; m->b[m->n++]=0x80; m->b[m->n++]=0x03; vfield(m,1,(uint64_t)status); }
static void msg_state(buf* m,int type,const char* road){
    buf mv; mv.n=0; vfield(&mv,1,(uint64_t)type);
    buf rd; rd.n=0; sfield(&rd,1,road);
    buf step; step.n=0; ld(&step,1,mv.b,mv.n); ld(&step,2,rd.b,rd.n);
    m->n=0; m->b[m->n++]=0x80; m->b[m->n++]=0x06; ld(m,1,step.b,step.n);
}
static void msg_pos(buf* m,int meters,const char* cur){
    buf dist; dist.n=0; vfield(&dist,1,(uint64_t)meters); sfield(&dist,2,"0.3"); vfield(&dist,3,2);
    buf sd; sd.n=0; ld(&sd,1,dist.b,dist.n);
    buf cr; cr.n=0; sfield(&cr,1,cur);
    m->n=0; m->b[m->n++]=0x80; m->b[m->n++]=0x07; ld(m,1,sd.b,sd.n); ld(m,3,cr.b,cr.n);
}

/* append an aasdk frame header+payload (plaintext/unencrypted) to a byte stream */
static void wire_hdr(buf* w,int ch,int flags,size_t len){
    w->b[w->n++]=(uint8_t)ch; w->b[w->n++]=(uint8_t)flags;
    w->b[w->n++]=(uint8_t)(len>>8); w->b[w->n++]=(uint8_t)(len&0xff);
    if((flags&0x03)==0x01){ w->b[w->n++]=0;w->b[w->n++]=0;w->b[w->n++]=0;w->b[w->n++]=(uint8_t)len; } /* FIRST total */
}
static void wire_plain(buf* w,int ch,int flags,const uint8_t* p,size_t n){ wire_hdr(w,ch,flags,n); memcpy(w->b+w->n,p,n); w->n+=n; }
static void wire_enc_hdr(buf* w,int ch,int flags,size_t clen){ wire_hdr(w,ch,flags|0x08,clen); /* ciphertext bytes follow */
    for(size_t k=0;k<clen;k++) w->b[w->n++]=0xCC; }

int main(void){
    /* 1) unencrypted BULK nav status=1 */
    { aa_tap_t t; aa_tap_init(&t); buf m; msg_status(&m,1);
      buf w; w.n=0; wire_plain(&w,AA_CH_NAV,0x03,m.b,m.n);
      aa_tap_rx(&t,w.b,w.n); aa_tap_reset(&t);
      assert(t.nav.active==1); }

    /* 2) encrypted BULK nav state: rx(header+ciphertext) then ssl(plaintext), flushed by a trailing frame */
    { aa_tap_t t; aa_tap_init(&t); buf m; msg_state(&m,17,"Hauptstr");
      buf w; w.n=0; wire_enc_hdr(&w,AA_CH_NAV,0x03,m.n);     /* ciphertext length == plaintext length (arbitrary) */
      aa_tap_rx(&t,w.b,w.n);                                 /* consumes ciphertext, pending */
      aa_tap_ssl(&t,m.b,m.n);                                /* decrypted plaintext */
      aa_tap_reset(&t);                                      /* flush */
      assert(t.nav.have_maneuver && t.nav.maneuver_type==17);
      assert(t.nav.have_road_next && !strcmp(t.nav.road_next,"Hauptstr")); }

    /* 3) interleave: enc nav state, then an enc channel-12 frame (ignored), then enc nav position */
    { aa_tap_t t; aa_tap_init(&t);
      buf s; msg_state(&s,8,"Ring");
      buf p; msg_pos(&p,300,"A5");
      uint8_t junk[20]; memset(junk,0x55,sizeof junk);
      buf w; w.n=0;
      wire_enc_hdr(&w,AA_CH_NAV,0x03,s.n);
      /* interleave ssl calls must match frame order: feed rx of frame1, ssl1, rx of frame2(ch12), ssl2(junk), rx frame3, ssl3 */
      aa_tap_rx(&t,w.b,w.n); aa_tap_ssl(&t,s.b,s.n);
      w.n=0; wire_enc_hdr(&w,12,0x03,sizeof junk);           /* channel 12, not nav */
      aa_tap_rx(&t,w.b,w.n); aa_tap_ssl(&t,junk,sizeof junk);/* ignored (ch!=10) */
      w.n=0; wire_enc_hdr(&w,AA_CH_NAV,0x03,p.n);
      aa_tap_rx(&t,w.b,w.n); aa_tap_ssl(&t,p.b,p.n);
      aa_tap_reset(&t);
      assert(t.nav.have_maneuver && t.nav.maneuver_type==8);  /* from frame1, not clobbered by ch12 */
      assert(t.nav.have_dist && t.nav.dist_m==300);
      assert(t.nav.have_road_cur && !strcmp(t.nav.road_cur,"A5")); }

    /* 4) fragmented unencrypted nav state across FIRST/MIDDLE/LAST */
    { aa_tap_t t; aa_tap_init(&t); buf m; msg_state(&m,11,"Teststrasse");
      size_t a=m.n/3, b2=m.n/3;
      buf w; w.n=0;
      wire_plain(&w,AA_CH_NAV,0x01,m.b,a);                   /* FIRST */
      wire_plain(&w,AA_CH_NAV,0x00,m.b+a,b2);                /* MIDDLE */
      wire_plain(&w,AA_CH_NAV,0x02,m.b+a+b2,m.n-a-b2);       /* LAST */
      aa_tap_rx(&t,w.b,w.n); aa_tap_reset(&t);
      assert(t.nav.have_maneuver && t.nav.maneuver_type==11);
      assert(t.nav.have_road_next && !strcmp(t.nav.road_next,"Teststrasse")); }

    /* 5) split recv: same as (1) but delivered one byte at a time */
    { aa_tap_t t; aa_tap_init(&t); buf m; msg_status(&m,3);
      buf w; w.n=0; wire_plain(&w,AA_CH_NAV,0x03,m.b,m.n);
      for(size_t k=0;k<w.n;k++) aa_tap_rx(&t,w.b+k,1);
      aa_tap_reset(&t);
      assert(t.nav.active==3); }

    printf("AA-TAP OK (unenc/enc/interleave/fragment/split all recovered)\n");
    return 0;
}
