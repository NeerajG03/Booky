package app.booky;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.*;

/** Sparse two-word retrieval followed by local edit alignment. No assumed chapter order or speed. */
final class Transcript {
  // Retain the original span even when a printed compound is a single spoken word.
  static final Pattern TOKEN=Pattern.compile(
      "[\\p{L}\\p{N}][\\p{L}\\p{N}\\p{M}]*(?:['’ʼ‐‑\\u00ad-][\\p{L}\\p{N}][\\p{L}\\p{N}\\p{M}]*)*");
  static final class Token {
    final String text;
    final int row,start,end;
    int[] characterTimes;
    Token(String text,int row,int start,int end) {
      this.text=text; this.row=row; this.start=start; this.end=end;
    }
  }
  final ArrayList<Token> book=new ArrayList<>();
  // Flat linked buckets avoid allocating a map/list per bigram for large EPUBs.
  final int[] heads,next;
  static String clean(String value) {
    String lower=value.toLowerCase(Locale.ROOT).replace("'","").replace("’","")
        .replace("ʼ","").replace("-","").replace("‐","").replace("‑","").replace("\u00ad","");
    if(!lower.chars().allMatch(c -> c<128))
      lower=Normalizer.normalize(lower,Normalizer.Form.NFD).replaceAll("\\p{M}+","");
    return lower;
  }
  Transcript(List<String> rows) {
    for(int r=0;r<rows.size();r++) {
      Matcher m=TOKEN.matcher(rows.get(r));
      while(m.find())book.add(new Token(clean(m.group()),r,m.start(),m.end()));
    }
    int slots=256;
    while(slots<book.size()*2 && slots<(1<<21))slots*=2;
    heads=new int[slots]; next=new int[book.size()];
    Arrays.fill(heads,-1);
    for(int i=book.size()-2;i>=0;i--) {
      int key=bucket(book,i);
      next[i]=heads[key]; heads[key]=i;
    }
  }
  int bucket(List<Token> words,int i) {
    int x=words.get(i).text.hashCode()*1000003+words.get(i+1).text.hashCode();
    return (x^(x>>>16))&(heads.length-1);
  }
  static List<Token> spoken(String[] pieces,float[] times,int base) {
    ArrayList<Token> result=new ArrayList<>();
    StringBuilder word=new StringBuilder();
    int start=0,last=0;
    int[] stamps=new int[64];
    for(int i=0;i<=pieces.length;i++) {
      String piece=i==pieces.length?" ":pieces[i].replace('▁',' ');
      if(piece.startsWith(" ") && word.length()>0) {
        String key=clean(word.toString());
        if(!key.isEmpty()) {
          Token token=new Token(key,0,start,last);
          token.characterTimes=Arrays.copyOf(stamps,key.length());
          result.add(token);
        }
        word.setLength(0);
      }
      if(i==pieces.length)break;
      int ms=base+Math.round(times[i]*1000);
      if(word.length()==0)start=ms;
      String part=clean(piece.trim());
      if(word.length()+part.length()>stamps.length)stamps=Arrays.copyOf(stamps,2*(word.length()+part.length()));
      Arrays.fill(stamps,word.length(),word.length()+part.length(),ms);
      word.append(part); last=ms;
    }
    return result;
  }

  static final class Hit {
    int score,first;
    int[] path;
  }

  // Smith-Waterman with inexpensive gaps for abridgements and recognition errors.
  Hit align(List<Token> speech,int center,int minimum) {
    int left=Math.max(minimum,center-24),right=Math.min(book.size(),center+speech.size()+32);
    Hit hit=new Hit();
    if(right<=left)return hit;
    int[][] dp=new int[speech.size()+1][right-left+1];
    int x=0,y=0;
    for(int i=1;i<dp.length;i++)for(int j=1;j<dp[i].length;j++) {
      boolean same=speech.get(i-1).text.equals(book.get(left+j-1).text);
      int value=Math.max(0,Math.max(dp[i-1][j-1]+(same?4:-3),Math.max(dp[i-1][j],dp[i][j-1])-2));
      dp[i][j]=value;
      if(value>hit.score){hit.score=value;x=i;y=j;}
    }
    hit.path=new int[speech.size()]; Arrays.fill(hit.path,-1);
    while(dp[x][y]>0) {
      if(dp[x][y]==dp[x-1][y]-2)x--;
      else if(dp[x][y]==dp[x][y-1]-2)y--;
      else {
        if(dp[x][y]==dp[x-1][y-1]+4)hit.path[x-1]=hit.first=left+y-1;
        x--; y--;
      }
    }
    return hit;
  }

  // A rare name can be decoded as several ordinary words, or fused with an article.
  // Only bridge between exact anchors with actual speech and a close spelling match.
  // No time is assigned to omissions, pauses, or unrelated replacement text.
  static int distance(String a,String b) {
    int[] cost=new int[b.length()+1];
    for(int j=0;j<cost.length;j++)cost[j]=j;
    for(int i=1;i<=a.length();i++) {
      int diagonal=cost[0]; cost[0]=i;
      for(int j=1;j<cost.length;j++){
        int above=cost[j];
        cost[j]=Math.min(Math.min(above,cost[j-1])+1,
            diagonal+(a.charAt(i-1)==b.charAt(j-1)?0:1));
        diagonal=above;
      }
    }
    return cost[b.length()];
  }

  // Conservative English sound keys for *paired* substitutions. Kept out of the
  // retrieval index: similar-sounding words alone must never locate a passage.
  static String soundKey(String word) {
    String s=word.replace("qu","kw").replace("ph","f").replace("ck","k")
        .replace("ch","k").replace("kh","k").replace("sh","s");
    StringBuilder result=new StringBuilder();
    char previous=0;
    for(int i=0;i<s.length();i++) {
      char c=s.charAt(i);
      if("aeiouy".indexOf(c)>=0) { previous=0; continue; }
      switch(c) {
        case 'z':c='s';break;
        case 'd':c='t';break;
        case 'c':case 'q':c='k';break;
        case 'v':c='f';break;
      }
      if(c!=previous)result.append(c);
      previous=c;
    }
    return result.toString();
  }

  static int soundCost(String printed,String heard) {
    if(printed.length()<5 || heard.length()<4 || Math.abs(printed.length()-heard.length())>3)
      return 99;
    String a=soundKey(printed),b=soundKey(heard);
    if(a.length()<3 || b.length()<3 || a.charAt(0)!=b.charAt(0))return 99;
    if(a.equals(b) && a.length()>=4)return 0;
    int edits=distance(printed,heard);
    if(edits<=Math.min(2,printed.length()/4))return 1;
    if(a.length()>=5 && b.length()>=4 && distance(a,b)==1)return 2;
    return 99;
  }

  // An uncommon long word may lose its first consonant or acquire extra
  // vowels. Require a substantial intact stem, not just a shared sound key.
  static boolean retainedStem(String text,String heard) {
    if(text.length()<8 || heard.length()<7 || Math.abs(text.length()-heard.length())>3)
      return false;
    int suffix=0;
    while(suffix<Math.min(text.length(),heard.length()) &&
        text.charAt(text.length()-1-suffix)==heard.charAt(heard.length()-1-suffix))suffix++;
    if(suffix<6 || suffix==Math.min(text.length(),heard.length()) ||
        soundKey(text.substring(text.length()-suffix)).length()<4)return false;
    String a=soundKey(text),b=soundKey(heard);
    return Math.min(a.length(),b.length())>=4 && distance(a,b)<=1 && distance(text,heard)<=3;
  }

  static boolean close(String text,String heard) {
    return text.equals(heard) || (text.length()>=6 &&
        distance(text,heard)<=Math.min(2,text.length()/5)) || retainedStem(text,heard);
  }

  // Try the possible groupings of adjacent speech tokens. Each printed word
  // needs its own phonetic support and its own measured time interval.
  List<Alignment.Word> phrase(int first,int count,int left,int right,List<Token> speech,
                              int[] starts,SpeechEnergy energy) {
    if(count<2 || right-left-1<count)return Collections.emptyList();
    ArrayList<Alignment.Word> best=new ArrayList<>();
    int lowest=Integer.MAX_VALUE;
    // A gap contains at most four spoken units, so at most eight partitions.
    for(int mask=0;mask<(1<<(right-left-2));mask++) {
      if(Integer.bitCount(mask)!=count-1)continue;
      ArrayList<Alignment.Word> result=new ArrayList<>();
      int total=0,strong=0,begin=left+1;
      StringBuilder heard=new StringBuilder();
      for(int i=left+1;i<right;i++) {
        heard.append(speech.get(i).text);
        if(i+1!=right && (mask&(1<<(i-left-1)))==0)continue;
        Token text=book.get(first+result.size());
        String sound=heard.toString();
        int cost=soundCost(text.text,sound);
        if(cost==0)strong++;
        else if(close(text.text,sound))cost=1;
        total+=cost;
        int a=starts[begin],b=energy.offset(a,starts[i+1]);
        if(total>count || b-a<100 || b-a>1350 || !energy.supports(a,b))break;
        result.add(new Alignment.Word(text.row,text.start,text.end,a,b,true));
        begin=i+1; heard.setLength(0);
      }
      if(result.size()!=count || strong==0 || total>lowest)continue;
      if(total==lowest)best.clear(); else best=result;
      lowest=total;
    }
    return best;
  }

  // If another nearby word was lost, only recover an unambiguous long term
  // touching an exact anchor. Never stretch its highlight over the lost word.
  List<Alignment.Word> edgeTerm(int first,int count,int left,int right,List<Token> speech,
                                int[] starts,SpeechEnergy energy) {
    for(int side=0;side<2;side++) {
      Token text=book.get(first+(side==0?0:count-1));
      int i=side==0?left+1:right-1;
      String heard=speech.get(i).text;
      if(text.text.length()<8 || heard.length()<7 || !close(text.text,heard))continue;
      int a=starts[i],b=energy.offset(a,starts[i+1]);
      if(b-a>=150 && b-a<=1300 && energy.supports(a,b))
        return Collections.singletonList(new Alignment.Word(text.row,text.start,text.end,a,b,true));
    }
    return Collections.emptyList();
  }

  // Local alignment can end at the last familiar word before a window seam.
  // Restore an exact trailing anchor only when at least two intervening words pass
  // the same bounded lexical and acoustic checks as an internal phrase.
  void extendTail(int[] path,List<Token> speech,int[] starts,SpeechEnergy energy) {
    int left=path.length-1;
    while(left>=0 && path[left]<0)left--;
    if(left<1 || path[left-1]!=path[left]-1)return;
    for(int right=left+3;right<Math.min(left+6,path.length);right++) {
      for(int count=2;count<=3;count++) {
        int j=path[left]+count+1;
        if(j>=book.size() || !book.get(j).text.equals(speech.get(right).text))continue;
        path[right]=j;
        if(recover(left,right,path,speech,starts,energy).size()>=2)return;
        path[right]=-1;
      }
    }
  }

  List<Alignment.Word> recover(int left,int right,int[] path,List<Token> speech,int[] starts,
                               SpeechEnergy energy) {
    int first=path[left]+1,count=path[right]-first;
    if(count<1 || count>3 || right-left<2 || right-left>5)return Collections.emptyList();
    boolean context=left>0 && path[left-1]==path[left]-1 && path[left-1]>=0 ||
        right+1<path.length && path[right+1]==path[right]+1;
    if(!context)return Collections.emptyList();
    Token firstToken=book.get(first);
    if(book.get(path[left]).row!=firstToken.row || book.get(path[right]).row!=firstToken.row)
      return Collections.emptyList();
    int from=starts[left+1],until=starts[right];
    if(until-from<100 || until-from>(count==3?2600:2100))return Collections.emptyList();
    StringBuilder printed=new StringBuilder(),heard=new StringBuilder();
    for(int j=first;j<first+count;j++)printed.append(book.get(j).text);
    for(int i=left+1;i<right;i++)heard.append(speech.get(i).text);
    int n=printed.length();
    if(n<4 || n>36 || heard.length()>42)return Collections.emptyList();
    if(!printed.toString().contentEquals(heard)) {
      if(count>1) {
        List<Alignment.Word> grouped=phrase(first,count,left,right,speech,starts,energy);
        if(!grouped.isEmpty())return grouped;
        // Keep a supported adjacent pair even when an extra spoken word
        // differs. Never assign the unmatched unit to either name.
        if(count==3 && right-left==4) {
          List<Alignment.Word> front=phrase(first,2,left,right-1,speech,starts,energy);
          List<Alignment.Word> back=phrase(first+1,2,left+1,right,speech,starts,energy);
          if(front.isEmpty()!=back.isEmpty())return front.isEmpty()?back:front;
        }
        return edgeTerm(first,count,left,right,speech,starts,energy);
      }
      if(!close(printed.toString(),heard.toString()))return Collections.emptyList();
    }
    // Splitting a fused token is allowed only at measured subword boundaries.
    int[] edges=new int[count+1];
    edges[0]=from; edges[count]=until;
    int chars=0;
    for(int j=1;j<count;j++) {
      chars+=book.get(first+j-1).text.length();
      int k=chars;
      for(int i=left+1;i<right;i++){
        Token part=speech.get(i);
        if(k<part.text.length()){
          if(k>0 && part.characterTimes[k]==part.characterTimes[k-1])return Collections.emptyList();
          edges[j]=k==0?starts[i]:part.characterTimes[k];
          break;
        }
        k-=part.text.length();
      }
    }
    ArrayList<Alignment.Word> result=new ArrayList<>();
    for(int j=0;j<count;j++) {
      Token text=book.get(first+j);
      int a=edges[j],b=energy.offset(a,edges[j+1]);
      if(b-a<55 || b-a>1500 || !energy.supports(a,b))return Collections.emptyList();
      result.add(new Alignment.Word(text.row,text.start,text.end,a,b,true));
    }
    return result;
  }

  List<Alignment.Word> match(String[] pieces,float[] times,float[] rms,int base,int start,int end,List<Alignment.Word> prior) {
    List<Token> speech=spoken(pieces,times,base);
    ArrayList<Alignment.Word> output=new ArrayList<>();
    if(speech.size()<2 || speech.size()>500)return output;
    Alignment.Word last=prior.isEmpty()?null:prior.get(prior.size()-1);
    SpeechEnergy energy=new SpeechEnergy(rms,base);
    int[] starts=new int[speech.size()];
    for(int i=0;i<speech.size();i++) {
      Token t=speech.get(i);
      int next=i+1<speech.size()?speech.get(i+1).start:t.end+400;
      starts[i]=energy.onset(t.start,next);
      if(i>0 && starts[i-1]>speech.get(i-1).start+100)
        starts[i]=Math.max(starts[i],Math.min(starts[i-1]+120,next-60));
    }
    int cursor=0,hi=book.size();
    if(last!=null)while(cursor<hi) {
      int mid=(cursor+hi)>>>1;
      Token t=book.get(mid);
      if(t.row<last.row || t.row==last.row && t.start<=last.start)cursor=mid+1; else hi=mid;
    }
    HashMap<Integer,Integer> votes=new HashMap<>();
    for(int i=0;i+1<speech.size();i++) {
      int n=0;
      for(int j=heads[bucket(speech,i)];j>=0 && n<100;j=next[j]) {
        if(j<cursor-12 || !book.get(j).text.equals(speech.get(i).text)
            || !book.get(j+1).text.equals(speech.get(i+1).text))continue;
        votes.merge((j-i+8)>>4,1,Integer::sum); n++;
      }
    }
    ArrayList<Integer> candidates=new ArrayList<>(votes.keySet());
    candidates.sort((a,b)->Integer.compare(votes.get(b),votes.get(a)));
    if(candidates.size()>8)candidates.subList(8,candidates.size()).clear();
    candidates.add(cursor>>4);
    Hit best=new Hit();
    int rival=0;
    for(int key:candidates) {
      Hit h=align(speech,key*16,Math.max(0,cursor-12));
      if(h.score>best.score) {
        if(Math.abs(h.first-best.first)>12)rival=Math.max(rival,best.score);
        best=h;
      } else if(Math.abs(h.first-best.first)>12)rival=Math.max(rival,h.score);
    }
    boolean near=last!=null && start-last.endMs<3000 && Math.abs(best.first-cursor)<=12;
    if(best.score<(near?8:22) || (!near && best.score-rival<6))return output;
    extendTail(best.path,speech,starts,energy);
    int previous=-1;
    for(int i=0;i<speech.size();i++) {
      int j=best.path[i];
      if(j<0)continue;
      if(previous>=0 && previous+1<i && best.path[previous]+1<j) {
        for(Alignment.Word candidate:recover(previous,i,best.path,speech,starts,energy)) {
          if(candidate.startMs<start-160 || candidate.startMs>=end)continue;
          if(last!=null && (candidate.startMs<last.endMs || candidate.row<last.row ||
              candidate.row==last.row && candidate.start<last.end))continue;
          output.add(candidate);
          last=candidate;
        }
      }
      previous=i;
      if(j<cursor)continue;
      Token a=speech.get(i),b=book.get(j);
      if(starts[i]<start-160 || starts[i]>=end || last!=null && starts[i]<=last.startMs)continue;
      // Require another nearby anchor. Isolated common words are not useful time cues.
      boolean anchored=false;
      for(int k=Math.max(0,i-3);k<=Math.min(i+3,speech.size()-1);k++)
        if(k!=i && best.path[k]>=0 && Math.abs(best.path[k]-j)<=4)anchored=true;
      if(!anchored)continue;
      int until=i+1<speech.size()?starts[i+1]:Math.max(starts[i],a.end)+240;
      until=Math.min(until,Math.min(Math.max(a.end,starts[i])+500,starts[i]+1200));
      until=energy.offset(starts[i],until);
      if(until<=starts[i])continue;
      last=new Alignment.Word(b.row,b.start,b.end,starts[i],until);
      output.add(last);
    }
    return output;
  }
}
