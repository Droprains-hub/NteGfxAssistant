#pragma once

/* Clone the blank prefab under the original vertical layout. Never register the
 * clones with MonoReusableList, a graphics controller or the saved settings. */
enum { EXTRAS_COUNT=3, JOKE_CHOICES=3 };
static const uint16_t *const extra_titles[EXTRAS_COUNT]={
    u"DLSS",u"光线追踪",u"路径追踪",
};
static const uint16_t *const extra_options[JOKE_CHOICES]={
    u"开启",u"你关得掉吗？",u"<size=15>【此选项仅供娱乐，无任何作用】</size>",
};
typedef struct {
    P (*copy)(P,P,bool,P);
    P (*transform)(P,P);
    P (*game_object)(P,P);
    int (*index)(P,P);
    void (*move)(P,int,P);
    P (*dropdown)(P,P);
    void (*refresh)(P,P);
    void (*destroy)(P,P);
    bool (*visible)(P,P);
} ExtraApi;
static ExtraApi extra;
static void setup_extras(P b) {
    if(global_layout)return;
    if(!matches(b+0x8e6fff8,(uint32_t[]){0xb40000c1,0xf9400828,0xb4000088,0xb4000080})
       || !matches(b+0x8e6f994,(uint32_t[]){0xb40000c0,0xf9400808,0xb4000068,0xb9400900})
       || !matches(b+0xeb1fdd0,(uint32_t[]){0xf81e0ffe,0xa9014ff4,0xb4001020,0xf9400808})
       || !matches(b+0xeb1fff0,(uint32_t[]){0x1444f243,0x1444f242,0xb40000c0,0xf9400808})
       || !matches(b+0x8e74f54,(uint32_t[]){0xb40000c0,0xf9400808,0xb4000088,0xaa0803e0})
       || !matches(b+0x8e74f74,(uint32_t[]){0xf81f0ffe,0xb4000320,0xf9400809,0xb40002e9})
       || !matches(b+0xa939c34,(uint32_t[]){0xf81e0ffe,0xa9014ff4,0xd005b5f3,0x397f9e68})
       || !matches(b+0xa21c818,(uint32_t[]){0xf81e0ffe,0xa9014ff4,0xd005d688,0xaa0003f3})
       || !matches(b+0xbf035d0,(uint32_t[]){0x163257b0,0x163257c2,0x163257ae,0x163257c7})){
        LOGW("Graphics dropdown layout unavailable");
        return;
    }
    extra=(ExtraApi){
        .copy=(void*)(b+0x8e6fff8),
        .destroy=(void*)(b+0x8e6f994),
        .transform=(void*)(b+0xeb1fdd0),
        .game_object=(void*)(b+0xeb1fff0),
        .move=(void*)(b+0x8e74f54),
        .index=(void*)(b+0x8e74f74),
        .dropdown=(void*)(b+0xa939c34),
        .refresh=(void*)(b+0xa21c818),
        .visible=(void*)(b+0xbf035d0),
    };
}
static bool live_widget(P obj,const char *type) {
    return class_is(obj,type) && read_ptr(obj+16);
}
static P widget_component(P native_go,const char *type) {
    P components=read_ptr(native_go+64);
    int n=read_i32(native_go+72,0);
    if(!components || n<1 || n>48)return 0;
    for(int i=0;i<n;i++){
        P native=read_ptr(components+16*i+8);
        P managed=read_ptr(native+40);
        if(native && read_ptr(managed+16)==native && class_is(managed,type))return managed;
    }
    return 0;
}
static int widget_count(P list) {
    if(!class_is(list,"List`1"))return -1;
    int n=read_i32(list+24,-1);
    P array=read_ptr(list+16);
    return n>=0 && n<=128 && n<=read_i32(array+24,-1) ? n:-1;
}
static P widget_at(P list,int index) {
    if(index<0 || index>=widget_count(list))return 0;
    return read_ptr(read_ptr(list+16)+32+8*index);
}
static P pooled_widget(P list,int index,const char *type) {
    if(!live_widget(list,"MonoReusableList"))return 0;
    P item=widget_at(read_ptr(list+64),index);
    return live_widget(item,type)?item:0;
}
static bool unbound_event(P event,const char *type) {
    if(!class_is(event,type))return false;
    P calls=read_ptr(event+16),saved=read_ptr(event+24);
    return class_is(calls,"InvokableCallList") && class_is(saved,"PersistentCallGroup") &&
        widget_count(read_ptr(calls+16))==0 && widget_count(read_ptr(calls+24))==0 &&
        widget_count(read_ptr(saved+16))==0;
}
static bool same_text(P str,const uint16_t *text) {
    if(!str)return false;
    int n=0;
    while(text[n])n++;
    uint16_t buf[64];
    return n<=64 && read_i32(str+16,-1)==n &&
        read_mem(str+20,buf,n*2) && memcmp(buf,text,n*2)==0;
}
static P dropdown_options(P dropdown) {
    P data=read_ptr(dropdown+0x108);
    return class_is(data,"OptionDataList") ? read_ptr(data+16) : 0;
}
static P option_list(P dropdown) {
    P list=dropdown_options(dropdown);
    return widget_count(list)==JOKE_CHOICES?list:0;
}
static P template_dropdown(P row) {
    P box=read_ptr(row+0x40);
    if(!live_widget(box,"MonoUIContainer"))return 0;
    P go=read_ptr(box+24);
    if(!live_widget(go,"GameObject"))return 0;
    return widget_component(read_ptr(go+16),"MonoDropdownExtention");
}
static P label_string(const uint16_t *wanted) {
    P s=new_caption(0,wanted,0);
    return same_text(s,wanted)?s:0;
}
static P independent_dropdown(P row,P original) {
    P title=read_ptr(row+0x38),button=read_ptr(row+0x20);
    if(!live_widget(title,"Text") || !live_widget(button,"Button") ||
       !unbound_event(read_ptr(button+0xd8),"ButtonClickedEvent") ||
       !live_widget(read_ptr(row+0x40),"MonoUIContainer") ||
       read_ptr(read_ptr(row)+0x190)!=(P)extra.dropdown)return 0;

    // The game's template instantiates its nested control lazily.
    P dropdown=extra.dropdown(row,0);
    if(!live_widget(dropdown,"MonoDropdownExtention") || dropdown==original ||
       !live_widget(read_ptr(dropdown+0xe0),"Text") || !live_widget(read_ptr(dropdown+0xf0),"Text") ||
       !unbound_event(read_ptr(dropdown+0x110),"DropdownEvent") ||
       read_ptr(dropdown+0x110)==read_ptr(original+0x110))return 0;
    P list=option_list(dropdown), pristine=option_list(original);
    if(!list || !pristine || list==pristine)return 0;
    for(int i=0;i<JOKE_CHOICES;i++){
        P option=widget_at(list,i);
        if(!class_is(option,"OptionData") || option==widget_at(pristine,i))return 0;
    }
    return dropdown;
}
static bool bind_extra(P row,P original,int index) {
    P dropdown=independent_dropdown(row,original);
    if(!dropdown)return false;
    P list=option_list(dropdown),title=read_ptr(row+0x38);
    for(int i=0;i<JOKE_CHOICES;i++){
        P option=widget_at(list,i);
        P str=label_string(extra_options[i]);
        if(!str)return false;
        write_mem(option+16,&str,sizeof(str));
    }
    P text=label_string(extra_titles[index]);
    if(!text)return false;
    set_caption(title,text,0);
    write_i32(dropdown+0x100,0);
    extra.refresh(dropdown,0);
    return true;
}
static bool create_extras(P pool,P parent,int position) {
    P prefab=read_ptr(pool+32);
    if(!live_widget(prefab,"GameObject"))return false;
    P blank=widget_component(read_ptr(prefab+16),"MonoDropdownSetting");
    if(!live_widget(blank,"MonoDropdownSetting"))return false;
    P original=template_dropdown(blank);
    if(!original || !option_list(original))return false;
    P made[EXTRAS_COUNT]={0};
    for(int i=0;i<EXTRAS_COUNT;i++){
        P row=extra.copy(blank,parent,false,0);
        if(!live_widget(row,"MonoDropdownSetting") || row==blank)goto fail;
        P go=extra.game_object(row,0);
        if(!live_widget(go,"GameObject") || go==prefab)goto fail;
        made[i]=go;
        P tr=extra.transform(row,0);
        if(!live_widget(tr,"RectTransform") ||
            read_ptr(read_ptr(tr+16)+0xa0)!=read_ptr(parent+16) ||
            !bind_extra(row,original,i))goto fail;
        extra.move(tr,position+i,0);
    }
    LOGI("Graphics dropdowns ready");
    return true;
fail:
    for(int i=0;i<EXTRAS_COUNT;i++)if(made[i])extra.destroy(made[i],0);
    LOGW("Could not build independent graphics dropdowns");
    return false;
}
/* Reacquire from the live hierarchy on each visit. Unity can recycle a page.
 * The first real item is the render scale in the world, FPS at the title. */
static void graphics_extras(P settings) {
    static P owner, native_owner, first_item;
    static P controls[EXTRAS_COUNT], ids[EXTRAS_COUNT];
    static int attempts;
    if(!extra.copy || !settings)return;
    P group=pooled_widget(read_ptr(settings+0x78),1,"MonoSettingGroup");
    if(!group)return;
    P group_go=extra.game_object(group,0);
    if(!live_widget(group_go,"GameObject") || !extra.visible(group_go,0))return;
    P pool=read_ptr(group+0x48);
    P first=pooled_widget(pool,0,"MonoDropdownSetting");
    P parent=read_ptr(pool+40);
    if(!first || !live_widget(parent,"RectTransform"))return;
    P native=read_ptr(parent+16);
    if(owner!=parent || native_owner!=native || first_item!=first){
        owner=parent;
        native_owner=native;
        first_item=first;
        attempts=0;
        memset(controls,0,sizeof controls);
    }
    if(controls[0]){
        for(int i=0;i<EXTRAS_COUNT;i++){
            P dropdown=controls[i];
            if(!class_is(dropdown,"MonoDropdownExtention") || read_ptr(dropdown+16)!=ids[i]){
                controls[0]=0;
                return;
            }
            // Only reset our own visual value. Do not invoke a selection event.
            int value=read_i32(dropdown+0x100,-1);
            if(value>0 && value<JOKE_CHOICES){
                write_i32(dropdown+0x100,0);
                extra.refresh(dropdown,0);
            }
        }
        return;
    }
    if(attempts>=3)return;
    P anchor=extra.transform(first,0);
    if(!live_widget(anchor,"RectTransform") || read_ptr(read_ptr(anchor+16)+0xa0)!=native)return;
    P children=read_ptr(native+0x80);
    int count=read_i32(native+0x90,-1);
    int pos=extra.index(anchor,0);
    if(!children || count<1 || count>128 || pos<0 || pos>=count ||
        read_ptr(children+pos*8)!=read_ptr(anchor+16))return;
    P found[EXTRAS_COUNT]={0};
    int matches_found=0;
    for(int i=0;i<count;i++){
        P tr=read_ptr(children+8*i);
        P row=widget_component(read_ptr(tr+64),"MonoDropdownSetting");
        if(!row || row==first)continue;
        P label=read_ptr(row+0x38);
        if(!live_widget(label,"Text"))continue;
        for(int j=0;j<EXTRAS_COUNT;j++){
            if(!same_text(read_ptr(label+0xd8),extra_titles[j]))continue;
            P box=read_ptr(row+0x40);
            P go=read_ptr(box+0x68);
            P dd=widget_component(read_ptr(go+16),"MonoDropdownExtention");
            if(!dd || !same_text(read_ptr(widget_at(option_list(dd),1)+16),extra_options[1]))return;
            if(found[j])return;
            found[j]=dd;
            matches_found++;
        }
    }
    if(matches_found==EXTRAS_COUNT){
        for(int i=0;i<EXTRAS_COUNT;i++){
            controls[i]=found[i];
            ids[i]=read_ptr(found[i]+16);
        }
    }else if(matches_found==0){
        attempts++;
        create_extras(pool,parent,pos);
    }
}
