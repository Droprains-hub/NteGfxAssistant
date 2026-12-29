#pragma once

/* Keep the real settings controller and AndroidPerf indices intact. The replacement
 * is a Unity dropdown at the same sibling position with an independent event. */
static struct {
    void (*append)(P,P,P);
    void (*select)(P,int,P);
    void (*active)(P,bool,P);
} frame_api;

static bool setup_frame_menu(P base) {
    if (global_layout || !extra.copy || !set_caption || !new_caption ||
        !matches(base+0xa21cebc,(uint32_t[]){0xf81d0ffe,0xa90157f6,0xa9024ff4,0xf005edd5}) ||
        !matches(base+0xa21c9e0,(uint32_t[]){0xa9be57fe,0xa9014ff4,0xf005edd5,0x2a0103f4}) ||
        !matches(base+0xbf035c8,(uint32_t[]){0x163257bc,0x163257c4,0x163257b0,0x163257c2})) {
        LOGW("Frame menu layout unavailable");
        return false;
    }
    frame_api.append=(void*)(base+0xa21cebc); // Dropdown.AddOptions(List<OptionData>)
    frame_api.select=(void*)(base+0xa21c9e0); // Dropdown.value
    frame_api.active=(void*)(base+0xbf035c8); // GameObject.SetActive
    return true;
}

typedef struct {
    P row, dropdown, go, transform;
    int indices[FRAME_CHOICES];
    int selected;
} StockFrames;

static P row_dropdown(P row) {
    P box=read_ptr(row+0x40);
    if (!live_widget(box,"MonoUIContainer")) return 0;
    P go=read_ptr(box+0x68);
    if (!live_widget(go,"GameObject")) return 0;
    return widget_component(read_ptr(go+16),"MonoDropdownExtention");
}

/* Identify this setting by the complete set of rates, even on the login page
 * or after a language change. The legacy table can already have a fifth 120. */
static bool stock_frames(P row, P parent, StockFrames *out) {
    P dd=row_dropdown(row);
    if (!dd) return false;
    P list=dropdown_options(dd);
    int count=widget_count(list);
    if (count!=STOCK_CHOICES && count!=STOCK_CHOICES+1) return false;
    int value=read_i32(dd+0x100,-1);
    if (value<0 || value>=count) return false;
    StockFrames stock={.row=row,.dropdown=dd};
    for (int i=0;i<FRAME_CHOICES;i++) stock.indices[i]=-1;
    for (int i=0;i<count;i++) {
        P option=widget_at(list,i);
        if (!class_is(option,"OptionData")) return false;
        P str=read_ptr(option+16);
        int k=0;
        while (k<FRAME_CHOICES && !same_text(str,frame_choices[k].label)) k++;
        if (k==FRAME_CHOICES || stock.indices[k]!=-1 ||
            (k>=STOCK_CHOICES && frame_choices[k].rate!=120)) return false;
        stock.indices[k]=i;
        if (value==i) stock.selected=k;
    }
    for (int i=0;i<STOCK_CHOICES;i++) if (stock.indices[i]<0) return false;
    stock.go=extra.game_object(row,0);
    stock.transform=extra.transform(row,0);
    if (!live_widget(stock.go,"GameObject") || !live_widget(stock.transform,"RectTransform") ||
        read_ptr(read_ptr(stock.transform+16)+0xa0)!=read_ptr(parent+16)) return false;
    *out=stock;
    return true;
}

typedef struct {
    P pool, parent_id, source, source_id, original, original_id, go, go_id, dd, dd_id;
    int last;
} FrameBinding;
static FrameBinding binding;

static void discard_frame_row(P go) {
    frame_api.active(go,false,0);
    extra.destroy(go,0);
}

static bool make_frame_row(P pool,P parent,const StockFrames *stock) {
    P prefab=read_ptr(pool+32);
    if (!live_widget(prefab,"GameObject")) return false;
    P blank=widget_component(read_ptr(prefab+16),"MonoDropdownSetting");
    P title=read_ptr(stock->row+0x38);
    if (!blank || !live_widget(title,"Text")) return false;
    P text=read_ptr(title+0xd8);
    P original=template_dropdown(blank);
    int position=extra.index(stock->transform,0);
    if (!text || !original || !option_list(original) || position<0 || position>=128) return false;

    // Let Unity allocate and grow its own list. Each template has three separate
    // OptionData objects. AddOptions retains the data after the donor is destroyed.
    enum { COPIES=FRAME_CHOICES/JOKE_CHOICES };
    _Static_assert(COPIES*JOKE_CHOICES==FRAME_CHOICES,"dropdown option count");
    P made[COPIES]={0}, dd=0, tr=0, label=0;
    for (int i=0;i<COPIES;i++) {
        P row=extra.copy(blank,parent,false,0);
        if (!live_widget(row,"MonoDropdownSetting") || row==blank || row==stock->row) goto fail;
        P go=extra.game_object(row,0);
        if (!live_widget(go,"GameObject") || go==prefab || go==stock->go) goto fail;
        made[i]=go;
        P control=independent_dropdown(row,original);
        if (!control || control==stock->dropdown) goto fail;
        if (!i) {
            dd=control;
            label=read_ptr(row+0x38);
            tr=extra.transform(row,0);
            if (!live_widget(tr,"RectTransform") ||
                read_ptr(read_ptr(tr+16)+0xa0)!=read_ptr(parent+16)) goto fail;
        } else {
            if (control==dd) goto fail;
            frame_api.append(dd,option_list(control),0);
        }
    }
    P list=dropdown_options(dd);
    if (widget_count(list)!=FRAME_CHOICES) goto fail;
    P options[FRAME_CHOICES];
    for (int i=0;i<FRAME_CHOICES;i++) {
        options[i]=widget_at(list,i);
        if (!class_is(options[i],"OptionData")) goto fail;
        for (int j=0;j<i;j++) if (options[j]==options[i]) goto fail;
    }
    for (int i=0;i<FRAME_CHOICES;i++) {
        P str=label_string(frame_choices[i].label);
        if (!str || !write_mem(options[i]+16,&str,sizeof(str))) goto fail;
    }
    int choice=frame_index(atomic_load(&menu_choice));
    if (choice<0) choice=stock->selected;
    set_caption(label,text,0);
    write_i32(dd+0x100,choice);
    extra.refresh(dd,0);
    extra.move(tr,position,0);
    frame_api.active(made[0],true,0);
    if (!extra.visible(made[0],0) || extra.index(tr,0)!=position ||
        !extra.visible(stock->go,0)) goto fail;
    for (int i=1;i<COPIES;i++) discard_frame_row(made[i]);
    binding=(FrameBinding){
        pool,read_ptr(parent+16),stock->row,read_ptr(stock->row+16),
        stock->go,read_ptr(stock->go+16),made[0],read_ptr(made[0]+16),
        dd,read_ptr(dd+16),choice
    };
    frame_api.active(stock->go,false,0);
    LOGI("Frame dropdown ready, initial rate=%d",frame_choices[choice].rate);
    return true;
fail:
    for (int i=0;i<COPIES;i++) if (made[i]) discard_frame_row(made[i]);
    return false;
}

static bool same_frame_object(P obj, P id, const char *type) {
    return id && read_ptr(obj+16)==id && class_is(obj,type);
}

static void update_frame_menu(P settings) {
    static P attempted_parent;
    static int failures;
    P group=settings ? pooled_widget(read_ptr(settings+0x78),1,"MonoSettingGroup") : 0;
    P group_go=group ? extra.game_object(group,0) : 0;
    P pool=live_widget(group_go,"GameObject") && extra.visible(group_go,0) ? read_ptr(group+0x48) : 0;
    if (!live_widget(pool,"MonoReusableList")) pool=0;
    P parent=pool ? read_ptr(pool+40) : 0;
    P parent_id=live_widget(parent,"RectTransform") ? read_ptr(parent+16) : 0;
    if (parent_id!=attempted_parent) {
        attempted_parent=parent_id;
        failures=0;
    }
    if (binding.dd) {
        bool control=same_frame_object(binding.dd,binding.dd_id,"MonoDropdownExtention") &&
                     widget_count(dropdown_options(binding.dd))==FRAME_CHOICES;
        bool replacement=same_frame_object(binding.go,binding.go_id,"GameObject");
        bool source=same_frame_object(binding.source,binding.source_id,"MonoDropdownSetting") &&
                    same_frame_object(binding.original,binding.original_id,"GameObject");
        bool attached=source && replacement && control && binding.pool==pool &&
                      binding.parent_id==parent_id && extra.visible(binding.go,0);
        int selected=control ? read_i32(binding.dd+0x100,-1) : -1;
        bool changed=selected>=0 && selected<FRAME_CHOICES && selected!=binding.last;
        if (changed) {
            binding.last=selected;
            atomic_store(&menu_choice,frame_choices[selected].rate);
            LOGI("Frame dropdown selected rate=%d",frame_choices[selected].rate);
        }
        if (attached) {
            // Only send valid stock indices to the game's normal settings event.
            // Its controller can recycle the entire page during that callback.
            if (!changed && !extra.visible(binding.original,0)) return;
            StockFrames stock;
            if (stock_frames(binding.source,parent,&stock)) {
                if (extra.visible(stock.go,0)) frame_api.active(stock.go,false,0);
                // A legacy installation can natively save its own 120 option too.
                if (changed && stock.indices[selected]>=0 && selected!=stock.selected)
                    frame_api.select(stock.dropdown,stock.indices[selected],0);
                return;
            }
        }
        if (replacement) discard_frame_row(binding.go);
        if (source) frame_api.active(binding.original,true,0);
        binding=(FrameBinding){0};
        return;
    }
    if (!parent_id || failures>=3) return;
    P list=read_ptr(pool+64);
    int count=widget_count(list);
    for (int i=0;i<count;i++) {
        P row=widget_at(list,i);
        StockFrames stock;
        if (!live_widget(row,"MonoDropdownSetting") || !stock_frames(row,parent,&stock) ||
            !extra.visible(stock.go,0)) continue;
        if (!make_frame_row(pool,parent,&stock)) {
            failures++;
            LOGW("Frame dropdown unavailable, keeping the stock setting");
        }
        return;
    }
}
