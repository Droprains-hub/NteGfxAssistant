/* Paint only the game's own MonoSettingGraphicsTab label and sliced fill image.
 * All Unity calls are issued on the same UI thread as the manager's Update. */
#include "genshin_spectrum.h"

typedef void (*Populate)(P,P,P);
typedef void (*Dirty)(P,P);
typedef struct { float r,g,b,a; } GaugeTint;
typedef void (*SetTint)(P,GaugeTint,P);
static SetTint set_image_tint;
static Populate text_populate, image_populate;
static P (*new_caption)(P,const uint16_t *,P);
static void (*set_caption)(P,P,P);
static Dirty dirty_vertices;
static P load_text, load_image, text_id, image_id;
static uint64_t next_caption;
static const uint16_t message[] = u"天依可爱喵！";

/* VertexHelper owns separate reusable lists for each vertex attribute. Only use
 * already-allocated capacity. No managed allocations or retained vertex buffers. */
typedef struct { P list; void *data; int count, capacity; } Stream;
static bool get_stream(P vh, int index, const char *type, Stream *stream) {
    P list=read_ptr(vh+16+index*8);
    if(!class_is(list,"List`1")) return false;
    P array=read_ptr(list+16);
    if(!class_is(array,type)) return false;
    int count=read_i32(list+24,-1), capacity=read_i32(array+24,-1);
    if(count<=0 || count>capacity || capacity>1048576) return false;
    *stream=(Stream){list,(void*)clean_ptr(array+32),count,capacity};
    return true;
}
static void update_stream(Stream *stream,int count){
    write_i32(stream->list+24,count);
    uint32_t version=(uint32_t)read_i32(stream->list+28,0)+1u;
    write_mem(stream->list+28,&version,sizeof(version));
}
static void apply_spectrum(P vh,bool text) {
    if(!class_is(vh,"VertexHelper"))return;
    Stream stream[9];
    if(!get_stream(vh,0,"Vector3[]",stream) || !get_stream(vh,1,"Color32[]",stream+1))return;
    int n=stream[0].count;
    if(n!=stream[1].count || n<4 || n>256)return;
    float *xyz=stream[0].data;
    float minX=xyz[0],maxX=xyz[0];
    for(int i=0;i<n;i++){
        float x=xyz[i*3];
        if(!isfinite(x))return;
        if(x<minX)minX=x;
        if(x>maxX)maxX=x;
    }
    float width=maxX-minX;
    if(!(width>0.01f && width<20000.f))return;
    if(!text && n<=36 && n%4==0) {
        const char *types[]={"Vector2[]","Vector2[]","Vector2[]","Vector2[]","Vector3[]","Vector4[]","Int32[]"};
        int capacity=stream[0].capacity<stream[1].capacity?stream[0].capacity:stream[1].capacity;
        for(int i=2;i<=8;i++){
            if(!get_stream(vh,i,types[i-2],stream+i))return;
            if(i<8){
                if(stream[i].count!=n)return;
                if(capacity>stream[i].capacity)capacity=stream[i].capacity;
            }
        }
        if(stream[8].count==n/4*6) {
            void *channels[8];
            for(int i=0;i<8;i++)channels[i]=stream[i].data;
            int count=split_gauge(channels,stream[8].data,n,capacity,stream[8].capacity,width);
            if(count>n){
                for(int i=0;i<8;i++)update_stream(stream+i,count);
                update_stream(stream+8,count/4*6);
                n=count;
            }
        }
    }
    float phase=(float)(now_ms()%4800)/4800.f;
    uint32_t *colors=stream[1].data;
    for(int i=0;i<n;i++){
        float x=(xyz[i*3]-minX)/width;
        float hue=(text ? (x-1.f)*.50f-.035f : x*1.12f)-phase;
        colors[i]=spectrum_color(colors[i],hue,text);
    }
}
static void paint_text(P obj,P helper,P method){
    text_populate(obj,helper,method);
    if(obj==load_text && text_id && read_ptr(obj+16)==text_id)apply_spectrum(helper,true);
}
static void paint_image(P obj,P helper,P method){
    image_populate(obj,helper,method);
    if(obj==load_image && image_id && read_ptr(obj+16)==image_id)apply_spectrum(helper,false);
}
#include "genshin_extras.h"
#include "genshin_frame_menu.h"
static P graphics_tab(P manager,P *settings) {
    P stack=read_ptr(manager+OFF_MANAGER_STACK),page=0;
    if(class_is(stack,"Stack`1")){
        int n=read_i32(stack+OFF_STACK_COUNT,0);
        P items=read_ptr(stack+OFF_STACK_ITEMS);
        if(n>0 && n<=32 && n<=read_i32(items+OFF_ARRAY_LENGTH,0)){
            P context=read_ptr(items+OFF_ARRAY_DATA+8*(n-1));
            page=read_ptr(context+OFF_PAGE_COMPONENT);
        }
    }
    if(!class_is(page,"MonoSettingPage")){
        // On the title screen Settings is a dialog, in the world it is a page.
        if(!class_is(page,"MonoLoginMainPage"))return 0;
        P dialogs=read_ptr(manager+0x2b0);
        if(!class_is(dialogs,"LinkedList`1"))return 0;
        P node=read_ptr(dialogs+24);
        if(!class_is(node,"LinkedListNode`1"))return 0;
        page=read_ptr(read_ptr(node+0x28)+OFF_PAGE_COMPONENT);
        if(!class_is(page,"MonoSettingPage"))return 0;
    }
    *settings=page;
    P tab=read_ptr(page+0xc0);
    return class_is(tab,"MonoSettingGraphicsTab") && read_ptr(tab+16) ? tab:0;
}
static void animate_caption(P manager){
    uint64_t now=now_ms();
    if(now<next_caption)return;
    next_caption=now+100;
    P settings=0;
    P tab=graphics_tab(manager,&settings);
    // On the login page FPS is the first pooled item. Insert the presentation
    // rows first so the full nine-choice popup opens above the FPS field.
    if(dirty_vertices && tab) graphics_extras(settings);
    if(atomic_load(&menu_ready)) update_frame_menu(settings);
    if(!dirty_vertices)return;
    P label=tab ? read_ptr(tab+0x40):0;
    P image=tab ? read_ptr(tab+0x48):0;
    if(!class_is(label,"Text") || !class_is(image,"Image") ||
       !read_ptr(label+16) || !read_ptr(image+16) ||
       read_ptr(read_ptr(label)+0x2d0)!=(P)dirty_vertices ||
       read_ptr(read_ptr(image)+0x2d0)!=(P)dirty_vertices ||
       read_ptr(read_ptr(image)+0x270)!=(P)set_image_tint){
        load_text=load_image=0;
        return;
    }
    next_caption=now+32;
    load_text=label; load_image=image;
    text_id=read_ptr(label+16); image_id=read_ptr(image+16);
    if(!same_text(read_ptr(label+0xd8),message)){
        P replacement=label_string(message);
        if(replacement)set_caption(label,replacement,0);
    }
    // The original red CanvasRenderer tint multiplies the per-vertex gradient.
    // Neutralize only this Image’s RGB and keep the current animation opacity.
    GaugeTint tint;
    if(read_mem(image+0x24,&tint,sizeof tint) && (tint.r!=1 || tint.g!=1 || tint.b!=1)){
        set_image_tint(image,(GaugeTint){1,1,1,tint.a},0);
    }
    dirty_vertices(label,0);
    dirty_vertices(image,0);
}
static void setup_caption(P b){
    if(global_layout){
        LOGW("Graphics caption layout unavailable for Global");
        return;
    }
    P setter=b+0xfb53dd0,make=b+0x8d496d4,dirty=b+0xfb55e08;
    P text=b+0xfb54784, image=b+0xfb488a8, tint=b+0xfb55ad8;
    if(!matches(setter,(uint32_t[]){0xf81e0ffe,0xa9014ff4,0xb40003a1,0xb9401029})
       || !matches(make,(uint32_t[]){0xa9bd5ffe,0xa90157f6,0xa9024ff4,0xd0069474})
       || !matches(tint,(uint32_t[]){0xd10083ff,0xa9014ffe,0xbd402404,0x1e202080})
       || !matches(dirty,(uint32_t[]){0xa9bf4ffe,0xaa0003f3,0x94041d61,0x37000180})
       || !matches(text,(uint32_t[]){0xd10643ff,0x6d1223e9,0xf9009bfd,0xa9146ffe})
       || !matches(image,(uint32_t[]){0xaa0003e8,0xf84e0d09,0xb40000c9,0xf9400929})){
        LOGW("Graphics caption ABI unavailable"); return;
    }
    set_image_tint=(SetTint)tint;
    new_caption=(void*)make;
    set_caption=(void*)setter;
    A64HookFunction((void*)text,(void*)paint_text,(void**)&text_populate);
    A64HookFunction((void*)image,(void*)paint_image,(void**)&image_populate);
    if(text_populate && image_populate) dirty_vertices=(Dirty)dirty;
    if(dirty_vertices || menu_requested) setup_extras(b);
    LOGI("Native graphics caption ready=%d",dirty_vertices!=NULL);
}
