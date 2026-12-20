package app.booky;

import java.util.Arrays;

/** 10 ms energy envelope. Adjust ASR tokens that spill into a pause, never synthesize missing words. */
final class SpeechEnergy {
  final float[] rms;
  final float gate;
  final int base;
  SpeechEnergy(float[] rms,int base) {
    this.rms=rms;
    this.base=base;
    float[] sorted=rms.clone();
    Arrays.sort(sorted);
    if(sorted.length==0) {gate=0;return;}
    float floor=sorted[sorted.length/10],voice=sorted[sorted.length*85/100];
    gate=voice<.0001f || floor>voice*.3f ? 0 :
        Math.max(voice*.065f,Math.min(voice*.17f,floor*2.8f));
  }
  static float[] trace(float[] pcm,int length,int rate) {
    float[] energy=new float[(int)(100L*length/rate)];
    int pos=0;
    for(int i=0;i<energy.length;i++) {
      int to=(int)((i+1L)*rate/100);
      double square=0;
      int n=to-pos;
      while(pos<to) { float value=pcm[pos++]; square+=value*value; }
      energy[i]=(float)Math.sqrt(square/n);
    }
    return energy;
  }
  boolean voiced(int i) {
    return i>=0 && i+1<rms.length && rms[i]>gate && rms[i+1]>gate;
  }
  int onset(int ms,int limit) {
    if(gate==0)return ms;
    int i=Math.max(0,(ms-base)/10),first=i;
    while(first<rms.length-1 && first<i+60 && !voiced(first))first++;
    int onset=base+first*10;
    // A transducer can emit two short words before speech resumes. Permit the
    // first to move slightly past the second estimate only across a long silence.
    int tolerance=first-i>=20 ? 100 : -35;
    if(first-i<5 || onset>=limit+tolerance || !voiced(first))return ms;
    int preceding=i;
    while(preceding>0 && preceding>i-10 && !voiced(preceding-1))preceding--;
    return first-preceding>=10 ? Math.max(ms,onset-30) : ms;
  }
  boolean supports(int start,int end) {
    if(gate==0)return false;
    int frames=0,sound=0,quiet=0;
    for(int i=Math.max(0,(start-base)/10);i<rms.length && base+i*10<end;i++){
      frames++;
      if(voiced(i)){sound++;quiet=0;}
      else if(++quiet>24)return false;
    }
    return frames>=5 && sound>=4 && sound*4>=frames;
  }
  int offset(int start,int end) {
    if(gate==0 || end-start<160)return end;
    int right=Math.min(rms.length-2,(end-base)/10);
    int i=right;
    while(i>0 && base+i*10>start+30 && !voiced(i))i--;
    if(right-i<10 || !voiced(i))return end;
    return Math.max(start+60,base+i*10+60);
  }
}
