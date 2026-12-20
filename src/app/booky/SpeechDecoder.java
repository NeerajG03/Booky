package app.booky;

import android.content.Context;
import android.media.*;
import android.net.Uri;
import com.k2fsa.sherpa.onnx.*;
import java.io.*;
import java.nio.*;
import java.util.Arrays;

/** Android decoder uses a rolling mono buffer. Only the current window goes to the recognizer. */
final class SpeechDecoder implements AutoCloseable {
  static final class Window {
    int base,end; boolean done;
    String[] tokens={}; float[] times={},rms={};
  }
  private final MediaExtractor source=new MediaExtractor();
  private final MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
  private MediaCodec codec;
  private OfflineRecognizer recognizer;
  private boolean inputDone,eof;
  private int rate,channels,encoding=AudioFormat.ENCODING_PCM_16BIT;
  private float[] pcm;
  private int count,origin=-1;
  int duration;

  void open(Context context, Uri uri, int through) throws Exception {
    Mp3Index frames="file".equals(uri.getScheme()) ? Mp3Index.read(uri.getPath()) : null;
    if(frames!=null && through>3000) {
      int frame=frames.frame(through-2600);
      origin=frames.time(frame);
      int offset=frames.offset(frame);
      try(FileInputStream file=new FileInputStream(uri.getPath())){
        source.setDataSource(file.getFD(),offset,file.getChannel().size()-offset);
      }
    } else if("file".equals(uri.getScheme()))source.setDataSource(uri.getPath());
    else source.setDataSource(context,uri,null);
    for(int i=0;i<source.getTrackCount();i++) {
      MediaFormat format=source.getTrackFormat(i);
      String mime=format.getString(MediaFormat.KEY_MIME);
      if(mime==null || !mime.startsWith("audio/"))continue;
      source.selectTrack(i);
      if(format.containsKey(MediaFormat.KEY_DURATION))
        duration=(int)Math.min(Integer.MAX_VALUE,format.getLong(MediaFormat.KEY_DURATION)/1000);
      rate=format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
      channels=format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
      if(frames!=null)duration=frames.duration(); else if(through>2000)source.seekTo((through-2000L)*1000,MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
      codec=MediaCodec.createDecoderByType(mime);
      codec.configure(format,null,null,0);
      codec.start();
      break;
    }
    if(codec==null)throw new IOException("No audio track");
    OfflineTransducerModelConfig transducer=new OfflineTransducerModelConfig();
    transducer.setEncoder("align/encoder.onnx");
    transducer.setDecoder("align/decoder.onnx");
    transducer.setJoiner("align/joiner.onnx");
    OfflineModelConfig model=new OfflineModelConfig();
    model.setTransducer(transducer);
    model.setTokens("align/tokens.txt");
    model.setModelType("zipformer");
    model.setNumThreads(2);
    OfflineRecognizerConfig cfg=new OfflineRecognizerConfig();
    cfg.setModelConfig(model);
    recognizer=new OfflineRecognizer(context.getAssets(),cfg);
  }

  private void pump() throws Exception {
    if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
    if(!inputDone) {
      int i=codec.dequeueInputBuffer(1000);
      if(i>=0) {
        ByteBuffer buf=codec.getInputBuffer(i);
        buf.clear();
        int size=source.readSampleData(buf,0);
        if(size<0) {
          codec.queueInputBuffer(i,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);
          inputDone=true;
        } else {
          codec.queueInputBuffer(i,0,size,source.getSampleTime(),0);
          source.advance();
        }
      }
    }
    int i=codec.dequeueOutputBuffer(info,1000);
    if(i==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
      MediaFormat f=codec.getOutputFormat();
      int actual=f.getInteger(MediaFormat.KEY_SAMPLE_RATE);
      if(actual!=rate && count>0)throw new IOException("Changing audio sample rate");
      rate=actual;
      channels=f.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
      if(f.containsKey(MediaFormat.KEY_PCM_ENCODING))encoding=f.getInteger(MediaFormat.KEY_PCM_ENCODING);
      if(encoding!=AudioFormat.ENCODING_PCM_16BIT && encoding!=AudioFormat.ENCODING_PCM_FLOAT)
        throw new IOException("Unsupported decoded audio format");
    } else if(i>=0) {
      try {
        if(info.size>0) {
          if(origin<0)origin=(int)Math.max(0,info.presentationTimeUs/1000);
          ByteBuffer data=codec.getOutputBuffer(i).order(ByteOrder.nativeOrder());
          data.position(info.offset);
          int frames=info.size/(channels*(encoding==AudioFormat.ENCODING_PCM_FLOAT?4:2));
          if(pcm==null)pcm=new float[rate*22];
          if(count+frames>pcm.length)pcm=Arrays.copyOf(pcm,count+frames+rate);
          for(int frame=0;frame<frames;frame++) {
            float sum=0;
            for(int ch=0;ch<channels;ch++)sum+=encoding==AudioFormat.ENCODING_PCM_FLOAT
                ?data.getFloat():data.getShort()/32768f;
            pcm[count++]=sum/channels;
          }
        }
        eof=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;
      } finally { codec.releaseOutputBuffer(i,false); }
    }
  }

  Window next(int start) throws Exception {
    while(!eof && (origin<0 || origin+count*1000L/rate<start+18000L))pump();
    if(origin<0)throw new IOException("Empty audio track");
    Window w=new Window();
    w.base=origin;
    w.done=eof;
    w.end=eof?Math.max(start,origin+(int)(count*1000L/rate)):start+16000;
    int size=Math.min(count,(int)((start+18000L-origin)*rate/1000));
    if(size>rate/5) {
      w.rms=SpeechEnergy.trace(pcm,size,rate);
      OfflineStream stream=recognizer.createStream();
      try {
        stream.acceptWaveform(Arrays.copyOf(pcm,size),rate);
        recognizer.decode(stream);
        OfflineRecognizerResult result=recognizer.getResult(stream);
        w.tokens=result.getTokens(); w.times=result.getTimestamps();
        if(w.tokens.length!=w.times.length)throw new IOException("Speech timestamps unavailable");
      } finally {stream.release();}
    }
    int advance=Math.max(0,Math.min(count,(int)((w.end-2000L-origin)*rate/1000)));
    if(advance>0) {
      System.arraycopy(pcm,advance,pcm,0,count-advance);
      count-=advance; origin+=Math.round(advance*1000f/rate);
    }
    return w;
  }
  public void close() {
    if(recognizer!=null)recognizer.release();
    if(codec!=null)codec.release();
    source.release();
  }
}
