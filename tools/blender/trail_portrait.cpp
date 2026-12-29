// Orthographic studio render of a running pose in TRW1. Sends supersampled RGBA to ffmpeg.
#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <fstream>
#include <stdexcept>
#include <string>
#include <vector>

using namespace std;
constexpr int side = 1024;
struct Vec {
    float x, y, z;
    Vec operator+(Vec o) const { return {x+o.x, y+o.y, z+o.z}; }
    Vec operator*(float k) const { return {x*k, y*k, z*k}; }
    float dot(Vec o) const { return x*o.x+y*o.y+z*o.z; }
    Vec unit() const { return *this * (1.f/sqrtf(max(.000001f, dot(*this)))); }
};
struct Packed { int16_t x,y,z,j; int8_t nx,ny,nz,g; uint8_t r,gc,b,e; };
static_assert(sizeof(Packed)==16);
struct Vertex { Vec p,normal,color; float gloss,emission; };
struct Matrix {
    float m[12];
    Vec apply(Vec p,float w) const {
        auto row=[&](int i){return m[i]*p.x+m[i+1]*p.y+m[i+2]*p.z+m[i+3]*w;};
        return {row(0),row(4),row(8)};
    }
};
static array<uint8_t,4> pixels[side*side];
static float depth[side*side];
template<typename T> T get(ifstream &in) {
    T data;
    in.read(reinterpret_cast<char*>(&data), sizeof(data));
    return data;
}

void triangle(Vertex a,Vertex b,Vertex c) {
    float divisor=(b.p.y-c.p.y)*(a.p.x-c.p.x)+(c.p.x-b.p.x)*(a.p.y-c.p.y);
    if (abs(divisor)<.0001f) return;
    int x0=max(0,int(min({a.p.x,b.p.x,c.p.x}))), x1=min(side-1,int(max({a.p.x,b.p.x,c.p.x})));
    int y0=max(0,int(min({a.p.y,b.p.y,c.p.y}))), y1=min(side-1,int(max({a.p.y,b.p.y,c.p.y})));
    for (int y=y0;y<=y1;y++) for(int x=x0;x<=x1;x++){
        float u=((b.p.y-c.p.y)*(x-c.p.x)+(c.p.x-b.p.x)*(y-c.p.y))/divisor;
        float v=((c.p.y-a.p.y)*(x-c.p.x)+(a.p.x-c.p.x)*(y-c.p.y))/divisor;
        float w=1-u-v;
        if (min({u,v,w})<-.00001f) continue;
        Vec p=a.p*u+b.p*v+c.p*w;
        int i=y*side+x;
        if (depth[i]>p.z) continue;
        depth[i]=p.z;
        Vec n=(a.normal*u+b.normal*v+c.normal*w).unit(), color=a.color*u+b.color*v+c.color*w;
        float key=clamp(n.dot({-.51f,.64f,.565f}),0.f,1.f);
        float rim=powf(max(0.f,n.dot({.844f,.522f,-.12f})),3);
        float gloss=powf(max(0.f,n.dot({-.287f,.354f,.89f})),34)*a.gloss;
        auto channel=[&](float albedo,float tint){
            return uint8_t(255*clamp(albedo*(.67f+.48f*key+.14f*n.y+a.emission)+.38f*rim*tint+gloss*.58f,0.f,1.f));
        };
        pixels[i]={channel(color.x,.56f),channel(color.y,.93f),channel(color.z,1.f),255};
    }
}
int main(int argc,char** argv){
    if(argc!=5) return 2;
    ifstream in(argv[1],ios::binary);
    in.exceptions(ios::failbit|ios::badbit);
    if(get<uint32_t>(in)!=0x31575254) throw runtime_error("Expected a Trail Dash world");
    vector<Packed> src;
    vector<uint16_t> indices;
    float scale=0;
    int meshes=get<uint32_t>(in);
    while(meshes--){
        string name(get<uint8_t>(in),' ');
        in.read(name.data(),name.length());
        auto factor=get<float>(in);
        auto n=get<uint32_t>(in), count=get<uint32_t>(in);
        if(name!=argv[2]) {in.seekg(n*16+count*2,ios::cur);continue;}
        scale=factor/32767;
        src.resize(n);indices.resize(count);
        in.read(reinterpret_cast<char*>(src.data()),n*16);
        in.read(reinterpret_cast<char*>(indices.data()),count*2);
    }
    auto bones=get<uint8_t>(in),frames=get<uint8_t>(in);
    if(src.empty() || atoi(argv[3])<0 || frames==0) throw runtime_error("Missing character or pose");
    in.seekg(atoi(argv[3])*bones*sizeof(Matrix),ios::cur);
    vector<Matrix> rig(bones);
    in.read(reinterpret_cast<char*>(rig.data()),bones*sizeof(Matrix));
    float yaw=stof(argv[4]);
    auto view=[&](Vec v) -> Vec {
        float z=v.x*sinf(yaw)+v.z*cosf(yaw);
        return {v.x*cosf(yaw)-v.z*sinf(yaw),v.y*.997f-z*.077f,z*.997f+v.y*.077f};
    };
    vector<Vertex> verts;
    float l=20,r=-20,t=-20,b=20;
    for(auto v:src) {
        auto bone=rig.at(v.j);
        Vec p=view(bone.apply(Vec{float(v.x),float(v.y),float(v.z)}*scale,1));
        Vec n=view(bone.apply({float(v.nx),float(v.ny),float(v.nz)},0)).unit();
        verts.push_back({p,n,Vec{float(v.r),float(v.gc),float(v.b)}*(1.f/255),v.g/127.f,v.e/255.f});
        l=min(l,p.x);r=max(r,p.x);t=max(t,p.y);b=min(b,p.y);
    }
    float zoom=side*.92f/max(r-l,t-b);
    for(auto& v:verts) v.p={side/2+(v.p.x-(l+r)/2)*zoom,side/2-(v.p.y-(b+t)/2)*zoom,v.p.z};
    fill_n(depth,side*side,-100.f);
    for(size_t i=0;i<indices.size();i+=3) triangle(verts.at(indices[i]),verts.at(indices[i+1]),verts.at(indices[i+2]));
    return fwrite(pixels,4,side*side,stdout)==side*side?0:1;
}
