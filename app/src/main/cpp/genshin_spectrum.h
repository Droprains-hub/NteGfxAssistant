#pragma once
#include <stdint.h>
#include <math.h>
#include <string.h>

/* Unity Color32 is RGBA in memory. Keep all coverage/alpha from the original mesh. */
static uint32_t spectrum_color(uint32_t original,float hue,int text) {
    const int stops[][3]={
        {255,80,145},{255,133,69},{255,228,75},{99,242,117},
        {36,236,216},{68,179,255},{144,108,255},{244,83,239},{255,80,145},
    };
    float p=(hue-floorf(hue))*8.f;
    int k=(int)p;
    if(k<0 || k>=8)return original;
    uint32_t result=original&0xff000000u;
    for(int i=0;i<3;i++){
        float v=stops[k][i]+(stops[k+1][i]-stops[k][i])*(p-k);
        if(text)v+=.18f*(255.f-v);
        result|=((uint32_t)(v+.5f))<<(8*i);
    }
    return result;
}

/* Split the long horizontal spans of a sliced Image. Keep the end caps,
 * sprite coordinates, winding and layout. The existing VertexHelper is
 * cleared on the next rebuild, so no geometry accumulates across frames. */
static int split_gauge(void **attributes,int32_t *indices,int n,int maxVertices,int maxIndices,float width) {
    if(n<4 || n>36 || n%4 || width<=0 || !isfinite(width))return n;
    float *xyz=attributes[0];
    int parts[9]={0},out=n;
    for(int q=0;q<n/4;q++){
        const float *p=xyz+q*12;
        if(p[0]!=p[3] || p[6]!=p[9] || p[1]!=p[10] || p[4]!=p[7])return n;
        for(int i=0;i<6;i++){
            int index=indices[6*q+i];
            if(index<4*q || index>=4*q+4)return n;
        }
        float span=fabsf(p[6]-p[0])/width;
        if(!isfinite(span) || span>1.001f)return n;
        parts[q]=span>.12f ? 1+(int)(span*20.f) : 1;
        out+=4*(parts[q]-1);
    }
    if(out>maxVertices || (out/4)*6>maxIndices || out==n)return n;
    // Work backwards so destinations never overwrite an unprocessed source.
    const int stride[8]={3,1,2,2,2,2,3,4};
    int dst=out/4;
    for(int q=n/4-1;q>=0;q--){
        dst-=parts[q];
        int32_t original[6];
        memcpy(original,indices+6*q,sizeof original);
        for(int s=0;s<parts[q];s++){
            for(int i=0;i<6;i++)indices[(dst+s)*6+i]=original[i]+4*(dst+s-q);
        }
        for(int c=0;c<8;c++){
            int size=stride[c];
            if(c==1){
                uint32_t *rgba=attributes[1],colors[4];
                memcpy(colors,rgba+4*q,sizeof colors);
                for(int s=0;s<parts[q];s++)memcpy(rgba+4*(dst+s),colors,sizeof colors);
                continue;
            }
            float *values=attributes[c],src[16];
            memcpy(src,values+size*4*q,size*4*sizeof(float));
            for(int s=0;s<parts[q];s++){
                float *p=values+size*4*(dst+s);
                for(int v=0;v<4;v++){
                    int row=(v==1||v==2);
                    float t=(float)(s+(v>=2))/parts[q];
                    for(int i=0;i<size;i++){
                        float a=src[row*size+i],b=src[(3-row)*size+i];
                        p[v*size+i]=t==0?a:(t==1?b:a+(b-a)*t);
                    }
                }
            }
        }
    }
    return out;
}
