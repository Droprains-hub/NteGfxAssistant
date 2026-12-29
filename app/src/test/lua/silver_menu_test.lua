-- Run with Lua 5.4 from the project root. No client files or Android device required.
local script = (arg and arg[1]) or "app/src/main/cpp/silver_menu.lua"
local frame, mode, min, max = "t.MaxFPS", "r.DynamicRes.OperationMode",
    "r.DynamicRes.MinScreenPercentage", "r.DynamicRes.MaxScreenPercentage"
local primary, secondary = "r.ScreenPercentage", "r.SecondaryScreenPercentage.GameViewport"
local width = "r.Mobile.DesiredResX"
local custom, height = "r.CustomScreenPercentage", "r.BaseHeightScreenPercentage"
local mainPath = "Module/CommonSubModule/SubModule_GameSettingUI/Controller/c_UMG_Setting_Main"
local enginePath = "Global/GlobalSystem/GameSettingSystem/g_GraphicsSettingSystem"

local function fixture(saved, input, flags, lateAttach)
    flags = flags or 7
    local values = {
        [frame]=60, [mode]=0, [min]=50, [max]=100,
        [width]=1920, [primary]=100, [secondary]=0, [custom]=0, [height]=0,
    }
    local engine, controller, commands = {}, {}, {}
    function engine:ProcessCVarCommand(command)
        local key, value = command:match("^(%S+) (%S+)$")
        assert(values[key] and tonumber(value), "unexpected graphics command " .. command)
        commands[#commands+1] = command
        values[key] = tonumber(value)
    end
    local instance = {
        SettingListIndex2ID={102,100102}, SettingIDToIndex={[100102]=2}, List_Setting={count=2},
        ComBoxSelectionBind={}, stockChanges=0, current="60", active={}, rebuilds=0,
    }
    function instance.List_Setting:GetEntryListNum() return self.count end
    function instance.List_Setting:GetEntryClassIndex(index) assert(index == 1); return 1 end
    function instance.List_Setting:AddItem(kind) assert(kind==1); self.count=self.count+1 end
    function controller:UpdateSettingList()
        if self.rebuild then
            for _, w in pairs(self.active) do w:release() end
            self.List_Setting.count = 2
            self.SettingListIndex2ID = {102,100102}
            self.rebuilds = self.rebuilds + 1
        end
        return "ok"
    end
    function controller:OnHidden() return "hidden" end
    function controller:OnListSettingEntryInitialized(_, index, w)
        local id = self.SettingListIndex2ID[index+1]
        assert(id == 100102 and not self.ComBoxSelectionBind[id])
        self.ComBoxSelectionBind[id] = w
        w.ComboBox_Settings.options = {"30","45","60"}
        w.ComboBox_Settings.selected = self.current
        self:OnComboBoxSelectionChanged(0, self.current, w, index+1, true)
    end
    function controller:OnListSettingEntryReleased(_, _, w)
        assert(self.ComBoxSelectionBind[100102] == w)
        self.ComBoxSelectionBind[100102] = nil
    end
    function controller:OnComboBoxSelectionChanged(_, text, _, index, initial)
        assert(index == 2, "synthetic row reached game storage")
        if initial then return end
        assert(text=="30" or text=="45" or text=="60", "unsupported option reached game storage")
        self.stockChanges, self.current = self.stockChanges+1, text
        engine:ProcessCVarCommand("t.MaxFPS "..text)
    end
    function controller:OnComboBoxItemGenerated() end
    function controller:OnComboBoxOpened() end
    setmetatable(instance, {__index=controller})
    local env = setmetatable({
        package={loaded={[enginePath]=engine, [mainPath]=controller}},
        UE={
            ESlateVisibility={SelfHitTestInvisible=4, Collapsed=1},
            UKismetSystemLibrary={GetConsoleVariableStringValue=function(k) return tostring(values[k]) end},
        },
    }, {__index=_G})
    local step = assert(loadfile(script, "t", env))()
    local function tick(nextProfile, nextFlags)
        if nextProfile then input = nextProfile end
        if nextFlags then flags = nextFlags end
        return step(saved, input < 0 and input or (input | (flags << 28)))
    end
    assert(tick() == -1)
    if lateAttach then
        values[frame] = 45.0
        engine:ProcessCVarCommand("r.Mobile.DesiredResX 1920")
    else
        engine:ProcessCVarCommand("t.MaxFPS 60")
    end
    tick()
    assert(instance:UpdateSettingList() == "ok")
    assert(instance:UpdateSettingList() == "ok")
    assert(instance.List_Setting.count == 5 + ((flags >> 1) & 1) + ((flags >> 2) & 1))
    assert(instance.SettingIDToIndex[100102] == 2)
    instance.rebuild = true
    local function row(index)
        local w = {Txt_Title={}}
        local box = {}
        w.ComboBox_Settings = box
        function w.Txt_Title:SetText(t) self.text=t end
        function box:GetComboButtonWidget() return nil end
        function box:GetOptionCount() return #self.options end
        function box:GetOptionAtIndex(i) return self.options[i+1] end
        function box:GetSelectedOption() return self.selected end
        function box:GetSelectedIndex()
            for i, v in ipairs(self.options) do if v==self.selected then return i-1 end end
            return -1
        end
        function box:SetSelectedOption(text)
            self.selected=text
            instance:OnComboBoxSelectionChanged(1,text,w,index)
        end
        function box:ClearOptions() self.options={}; self:SetSelectedOption("") end
        function box:AddOption(text) self.options[#self.options+1]=text end
        function w:choose(text) instance:OnComboBoxSelectionChanged(1,text,self,index) end
        function w:release()
            instance:OnListSettingEntryReleased(1,index-1,self)
            instance.active[index] = nil
        end
        instance:OnListSettingEntryInitialized(1,index-1,w)
        instance.active[index] = w
        return w
    end
    return tick, row, values, commands, instance, engine
end

local tick, row, values, commands, menu, engine = fixture(0, 0)
local fps, fix, lock, dlss, ray, path = row(2), row(3), row(4), row(5), row(6), row(7)
assert(tick()==0 and #commands==1)
assert(table.concat(fps.ComboBox_Settings.options, "/") == "30/45/60/90/120/144/165/不限制")
for _, w in ipairs({dlss, ray, path}) do
    assert(w.ComboBox_Settings.selected == "喵？（仅供娱乐）")
    w:choose("关")
    assert(w.ComboBox_Settings.selected == "关" and tick()==0)
    w:choose("喵？（仅供娱乐）")
    assert(w.ComboBox_Settings.selected == "喵？（仅供娱乐）" and tick()==0)
end
assert(#commands == 1 and menu.stockChanges==0)
for _, cap in ipairs({90,120,144,165,255}) do
    local text = cap==255 and "不限制" or tostring(cap)
    fps:choose(text)
    assert(tick()==cap and values[frame]==(cap==255 and 0 or cap))
    assert(fps.ComboBox_Settings.selected==text and menu.stockChanges==0)
end
fps:choose("144")
values[frame] = 30
assert(tick()==144 and values[frame]==30) -- no guard
lock:choose("开")
assert(tick()==656 and values[frame]==144)
fix:choose("开")
assert(tick()==912 and values[secondary]==100 and values[min]==100)
values[frame], values[mode], values[primary], values[custom], values[height] = 30,1,67,960,720
tick()
assert(values[frame]==144 and values[mode]==0 and values[primary]==100)
assert(values[custom]==0 and values[height]==0)
local count = #commands
for i=1,100 do assert(tick()==912) end
assert(#commands==count) -- no periodic rewrites
assert(tick(-1)==-1)
values[frame],values[primary]=30,75
assert(tick()==-1 and values[frame]==30 and values[primary]==75)
assert(tick(0)==912 and values[frame]==144 and values[primary]==100)
engine:ProcessCVarCommand("t.MaxFPS 60")
assert(tick()==912 and values[frame]==144)
for _, w in ipairs({fix,lock,dlss,ray,path,fps}) do w:release() end
fps,fix,lock = row(2),row(3),row(4)
assert(fps.ComboBox_Settings.selected=="144" and fix.ComboBox_Settings.selected=="开")
values[secondary]=87 -- another writer wins when disabling
fix:choose("关")
assert(tick()==656 and values[secondary]==87 and values[min]==50)
lock:choose("关")
fps:choose("60")
assert(tick()==0 and values[frame]==60 and menu.stockChanges==1)
fps:choose("45")
lock:choose("开")
values[frame]=30
assert(tick()==512 and values[frame]==45)
local restart, create, actual = fixture(912, 0)
assert(restart()==912 and actual[frame]==144 and actual[secondary]==100)
assert(create(2).ComboBox_Settings.selected=="144")
assert(create(5).ComboBox_Settings.selected=="喵？（仅供娱乐）")
-- A legacy profile can contain a manual cap and the expanded menu at once.
-- Keep the saved menu choice and ignore the stale cap, including in its list.
local input = 91 | (85 << 8) | (120 << 17) | (3 << 26)
local loop, add, observed = fixture(912,input)
local manual = add(2)
assert(manual.ComboBox_Settings.selected=="144" and observed[frame]==144)
assert(table.concat(manual.ComboBox_Settings.options,"/")=="30/45/60/90/120/144/165/不限制")
observed[custom],observed[height]=1170,720
manual:choose("120")
assert(loop()==(768|120) and observed[frame]==120)
assert(observed[primary]==85 and observed[secondary]==120 and observed[custom]==1170 and observed[height]==720)
manual:choose("60")
assert(loop()==768 and observed[frame]==60)
assert(loop(165)==768 and observed[frame]==60)
assert(manual.ComboBox_Settings.selected=="60" and manual.ComboBox_Settings:GetOptionCount()==8)
assert(loop(0)==768 and observed[frame]==60 and manual.ComboBox_Settings.selected=="60")
manual:choose("91") -- stale option from the previous manual setting
assert(loop()==768 and observed[frame]==60)
local cycle, make, actualScale = fixture(0, 0)
local toggle = make(3)
actualScale[mode], actualScale[max], actualScale[min] = 1, 80, 45
toggle:choose("开")
assert(actualScale[max]==100 and actualScale[min]==100 and actualScale[mode]==0)
cycle((80 << 8) | (110 << 17))
toggle:choose("关")
assert(actualScale[primary]==80 and actualScale[secondary]==110)
assert(actualScale[min]==45 and actualScale[max]==80 and actualScale[mode]==1)

-- Restore a previously enabled game profile with every combination of assistant switches.
-- A hidden choice is remembered but must have no effect on the engine or the native store.
for mask=0,7 do
    local run, get, state, sent, page = fixture(144 | 768, 0, mask)
    local high, fixed, guard = mask & 1 ~= 0, mask & 2 ~= 0, mask & 4 ~= 0
    local cap = get(2)
    assert(cap.ComboBox_Settings:GetOptionCount() == (high and 8 or 3))
    assert(cap.ComboBox_Settings.selected == (high and "144" or "60"))
    assert(state[frame] == (high and 144 or 60) and state[min] == (fixed and 100 or 50))
    local index = 3
    if fixed then
        local w = get(index)
        assert(w.Txt_Title.text == "禁用动态分辨率" and w.ComboBox_Settings.selected == "开")
        index = index + 1
    end
    if guard then
        local w = get(index)
        assert(w.Txt_Title.text == "禁用跑图锁帧" and w.ComboBox_Settings.selected == "开")
        index = index + 1
    end
    local before = #sent
    for _, title in ipairs({"DLSS", "光线追踪", "路径追踪"}) do
        local w = get(index)
        assert(w.Txt_Title.text == title and w.ComboBox_Settings.selected == "喵？（仅供娱乐）")
        w:choose("关")
        w:release()
        assert(get(index).ComboBox_Settings.selected == "关")
        index = index + 1
    end
    assert(index - 1 == page.List_Setting.count and page.stockChanges == 0 and #sent == before)
    state[frame], state[primary] = 30, 74
    assert(run() == 912)
    assert(state[frame] == (guard and (high and 144 or 60) or 30))
    assert(state[primary] == (fixed and 100 or 74))
    if not high then
        cap:choose("165")
        assert(run() == 912 and page.stockChanges == 0)
        cap:choose("45")
        assert(run() == 912 and page.stockChanges == 1 and state[frame] == 45)
    end
end

local update, entry, game, writes, page = fixture(912, 0, 0)
local original, joke = entry(2), entry(3)
joke:choose("关")
assert(update(0, 1) == 912 and original.ComboBox_Settings.selected == "144" and game[frame] == 144)
assert(update(0, 0) == 912 and original.ComboBox_Settings.selected == "60" and game[frame] == 60)
assert(page.rebuilds == 0 and original.ComboBox_Settings:GetOptionCount() == 3)
assert(update(0, 4) == 912 and page.rebuilds == 1 and page.List_Setting.count == 6)
local runOnly = entry(3)
assert(runOnly.Txt_Title.text == "禁用跑图锁帧" and entry(4).ComboBox_Settings.selected == "关")
runOnly:choose("关")
assert(update() == 400)
assert(update(0, 2) == 400 and page.rebuilds == 2 and game[min] == 100)
assert(entry(3).Txt_Title.text == "禁用动态分辨率")
assert(update(0, 0) == 400 and game[min] == 50 and game[secondary] == 0)
assert(entry(3).Txt_Title.text == "DLSS" and page.stockChanges == 0)
assert(update(0, 7) == 400 and game[frame] == 144 and game[min] == 100)
assert(entry(5).Txt_Title.text == "DLSS" and page.List_Setting.count == 7)
assert(update(-1) == -1 and update(0, 0) == 400 and game[frame] == 60 and game[min] == 50)
local calls = #writes
game[frame] = 30
for i=1,100 do assert(update() == 400) end
assert(#writes == calls and game[frame] == 30)
local rebuilds = page.rebuilds
assert(page:OnHidden() == "hidden" and update(0, 7) == 400 and page.rebuilds == rebuilds)

do
    local legacy, item, current, writes, page, renderer = fixture((91<<10)|120,80,0)
    local cap = item(2)
    assert(current[frame]==80 and cap.ComboBox_Settings:GetOptionCount()==3)
    assert(legacy()==((80<<10)|120))
    cap:choose("165")
    assert(legacy()==((80<<10)|120) and page.stockChanges==0)
    cap:choose("45")
    assert(legacy()==((80<<10)|120) and current[frame]==80 and page.stockChanges==1)
    assert(legacy(80,1)==120 and current[frame]==120 and cap.ComboBox_Settings.selected=="120")
    assert(cap.ComboBox_Settings:GetOptionCount()==8)
    local n = #writes
    for i=1,100 do assert(legacy(i % 2 == 0 and 0 or 80,1)==120) end
    assert(#writes==n and current[frame]==120)
    assert(legacy(-1)==-1)
    current[frame]=30
    assert(legacy(80,1)==120 and current[frame]==120)
    assert(legacy(80,0)==((80<<10)|120) and current[frame]==80)
    assert(cap.ComboBox_Settings:GetOptionCount()==3 and cap.ComboBox_Settings.selected=="45")
    assert(legacy(165,0)==((165<<10)|120) and current[frame]==165)
    assert(legacy(0,0)==120 and current[frame]==45)
    assert(legacy(0,1)==120 and current[frame]==120)
    cap:choose("不限制")
    assert(legacy()==255 and current[frame]==0)
    local saved = legacy(80,0)
    assert(saved==((80<<10)|255) and current[frame]==80)
    renderer:ProcessCVarCommand("t.MaxFPS 60")
    assert(legacy()==saved and current[frame]==80)
    assert(legacy(0,0)==255 and current[frame]==60)
    local restart, get, restored = fixture(saved,0,1)
    assert(restart()==255 and restored[frame]==0 and get(2).ComboBox_Settings.selected=="不限制")
    local default, _, stock = fixture(saved,0,0)
    assert(default()==255 and stock[frame]==60)
end
do
    -- Losing manual access, enabling the menu without a selection or choosing
    -- an original preset never leaves the old manual cap behind.
    local run, get, state = fixture(80<<10,80,0)
    local cap = get(2)
    assert(state[frame]==80 and run(80,1)==0 and state[frame]==60)
    cap:choose("120")
    assert(run()==120 and state[frame]==120)
    cap:choose("60")
    assert(run()==0 and state[frame]==60)
    assert(run(80,0)==(80<<10) and state[frame]==80)
    assert(run(0,0)==0 and state[frame]==60)
    assert(run(0,1)==0 and state[frame]==60)
end
do
    -- The independent guard follows the active owner, also across pause/resume.
    local input = (3200<<32) | (125<<8) | (125<<17)
    local run, _, state, sent = fixture(768|120,input|80,6)
    assert(state[frame]==80 and state[width]==3200 and state[primary]==125 and state[min]==100)
    state[frame]=30
    assert(run()==((80<<10)|768|120) and state[frame]==80)
    assert(run(-1)==-1)
    state[frame]=30
    assert(run()==-1 and state[frame]==30)
    assert(run(input|80,6)==((80<<10)|768|120) and state[frame]==80)
    assert(run(input,7)==(768|120) and state[frame]==120)
    state[frame]=30
    assert(run()==(768|120) and state[frame]==120)
    assert(run(input|80,6)==((80<<10)|768|120) and state[frame]==80)
    local count = #sent
    for i=1,100 do run() end
    assert(#sent==count and state[min]==100 and state[width]==3200 and state[primary]==125)
    assert(run(input,6)==(768|120) and state[frame]==60 and state[min]==100)
end
do
    -- A late attach gets its baseline from the original CVar, without opening the menu.
    for _, flags in ipairs({0,1}) do
        local run, _, state = fixture(120,80,flags,true)
        assert(state[frame]==(flags==0 and 80 or 120))
        assert(run(0,0)==120 and state[frame]==45)
    end
end
do
    local profile = (3200 << 32) | (125 << 8) | (125 << 17)
    local run, _, state, sent, _, renderer = fixture(0, profile, 0)
    assert(state[width]==3200 and state[primary]==125 and state[secondary]==125)
    state[mode], state[min], state[primary] = 1, 50, 70
    local n = #sent
    for i=1,100 do run() end
    assert(#sent==n and state[primary]==70 and state[mode]==1 and state[min]==50)
    renderer:ProcessCVarCommand("r.Mobile.DesiredResX 1920")
    renderer:ProcessCVarCommand("r.SecondaryScreenPercentage.GameViewport -1")
    run()
    assert(state[width]==3200 and state[primary]==125 and state[secondary]==125)
    state[width] = 2048
    renderer:ProcessCVarCommand("t.MaxFPS 60")
    run()
    assert(state[width]==3200 and state[mode]==1 and state[min]==50)
    assert(run(-1)==-1)
    state[width]=1920
    run(3200 << 32)
    assert(state[width]==3200)
    run(0)
    renderer:ProcessCVarCommand("r.Mobile.DesiredResX 1600")
    run()
    assert(state[width]==1600)
end
do
    local run, get, state = fixture(0, 0)
    state[primary], state[secondary] = -1, -1
    local fixed = get(3)
    fixed:choose("开")
    run()
    assert(state[primary]==100 and state[secondary]==100)
    fixed:choose("关")
    run()
    assert(state[primary]==-1 and state[secondary]==-1)
end
print("Silver v52: 8 masks, FPS exclusivity, live changes, restart, legacy settings and resolution replay passed")
