#include <jni.h>
#include <net.h>
#include <algorithm>
#include <cmath>
#include <memory>
#include <vector>

#define JNI_METHOD(name) Java_ai_tahadeab_aravision_core_opencv_NcnnYoloSegDetector_##name

extern "C" JNIEXPORT jlong JNICALL JNI_METHOD(create)(JNIEnv* env, jobject, jstring param, jstring bin) {
    auto net = std::make_unique<ncnn::Net>();
    net->opt.num_threads = 2;
    net->opt.use_packing_layout = false;
    net->opt.use_fp16_storage = false;
    const char* p = env->GetStringUTFChars(param, nullptr);
    if (!p) return 0;
    int status = net->load_param(p);
    env->ReleaseStringUTFChars(param, p);
    if (status) return 0;
    const char* b = env->GetStringUTFChars(bin, nullptr);
    if (!b) return 0;
    status = net->load_model(b);
    env->ReleaseStringUTFChars(bin, b);
    return status ? 0 : reinterpret_cast<jlong>(net.release());
}

extern "C" JNIEXPORT void JNICALL JNI_METHOD(destroy)(JNIEnv*, jobject, jlong ptr) {
    delete reinterpret_cast<ncnn::Net*>(ptr);
}

// Registry contract: in0 RGB 320 square, out0 decoded [37,N] (xywh,
// document probability, 32 coefficients), out1 [32,80,80] prototypes.
extern "C" JNIEXPORT jbyteArray JNICALL JNI_METHOD(infer)(JNIEnv* env, jobject, jlong ptr,
        jbyteArray y, jbyteArray uv, jint w, jint h, jint rotation) {
    if (!ptr || !y || w<1 || h<1 || w>2048 || h>2048 || env->GetArrayLength(y)!=w*h ||
        (uv && env->GetArrayLength(uv)!=2*w*h) || rotation%90 || rotation<0 || rotation>270) return nullptr;
    std::vector<jbyte> luma(w*h), chroma(2*w*h);
    env->GetByteArrayRegion(y,0,w*h,luma.data());
    if (uv) env->GetByteArrayRegion(uv,0,2*w*h,chroma.data());
    auto index = [rotation](int x,int z,int n) {
        if (rotation==90) return (n-1-z)+x*n;
        if (rotation==180) return n*n-1-(z*n+x);
        if (rotation==270) return z+(n-1-x)*n;
        return z*n+x;
    };
    ncnn::Mat rgb(320,320,3);
    if (rgb.empty()) return nullptr;
    float* red=rgb.channel(0);
    float* green=rgb.channel(1);
    float* blue=rgb.channel(2);
    auto unit=[](float value){ return std::clamp(value/255.f,0.f,1.f); };
    for (int z=0;z<320;++z) for(int x=0;x<320;++x) {
        int i=((2*z+1)*h/640)*w+(2*x+1)*w/640;
        float a=static_cast<unsigned char>(luma[i]);
        float u=uv ? static_cast<unsigned char>(chroma[2*i])-128 : 0;
        float v=uv ? static_cast<unsigned char>(chroma[2*i+1])-128 : 0;
        int j=index(x,z,320);
        red[j]=unit(a+1.402f*v);
        green[j]=unit(a-.344136f*u-.714136f*v);
        blue[j]=unit(a+1.772f*u);
    }
    auto ex=reinterpret_cast<ncnn::Net*>(ptr)->create_extractor();
    ncnn::Mat det, proto;
    if (ex.input("in0",rgb) || ex.extract("out0",det) || ex.extract("out1",proto)) return nullptr;
    if (det.dims!=2 || det.h!=37 || det.w<1 || det.w>10000 || proto.dims!=3 ||
        proto.c!=32 || proto.w!=80 || proto.h!=80 || det.elemsize!=4 || proto.elemsize!=4 ||
        det.elempack!=1 || proto.elempack!=1) return nullptr;
    std::vector<int> candidates;
    for(int i=0;i<det.w;++i) if(det.row(4)[i]>=.45f) candidates.push_back(i);
    std::sort(candidates.begin(),candidates.end(),[&](int a,int b){return det.row(4)[a]>det.row(4)[b];});
    int largest=0;
    std::vector<jbyte> best;
    for(size_t k=0;k<std::min<size_t>(16,candidates.size());++k) {
        int i=candidates[k];
        float cx=det.row(0)[i],cy=det.row(1)[i],bw=det.row(2)[i],bh=det.row(3)[i];
        if(!(bw>0 && bh>0 && bw<=640 && bh<=640 && std::isfinite(cx) && std::isfinite(cy))) continue;
        std::vector<jbyte> mask(6400);
        int area=0;
        for(int z=0;z<80;++z) for(int x=0;x<80;++x) {
            int j=index(x,z,80);
            if(std::abs(4*(j%80)+2-cx)>bw/2 || std::abs(4*(j/80)+2-cy)>bh/2) continue;
            float logit=0;
            for(int c=0;c<32;++c) logit+=det.row(5+c)[i]*proto.channel(c)[j];
            if(logit>0) { mask[z*80+x]=-1; ++area; }
        }
        if(area>largest){ largest=area; best.swap(mask); }
    }
    if(!largest) return nullptr;
    auto result=env->NewByteArray(6400);
    if(result) env->SetByteArrayRegion(result,0,6400,best.data());
    return result;
}
