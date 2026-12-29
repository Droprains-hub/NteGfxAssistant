-- Silver Palace CN, UnLua 5.4. Loaded once per VM on the game thread.
-- Only a packed numeric profile enters this chunk. Never read scripts or commands from storage.
local FPS_ID, FIXED, GUARD, UNLIMITED = 100102, 256, 512, 255
local stock = { ["30"]=30, ["45"]=45, ["60"]=60 }
local extended = {90, 120, 144, 165, UNLIMITED}
local titles = {"禁用动态分辨率", "禁用跑图锁帧", "DLSS", "光线追踪", "路径追踪"}
local switches = {"关", "开"}
local jokes = {"关", "喵？（仅供娱乐）"}
local selected, manual, primary, secondary, reserved
local width, resolutionPending
local widthKey, primaryKey, secondaryKey = "r.Mobile.DesiredResX", "r.ScreenPercentage", "r.SecondaryScreenPercentage.GameViewport"
-- The assistant only grants access. Real choices survive hiding. Cosmetic choices
-- always start enabled for this VM, never touch preferences or issue commands.
local enabled = {[3]=true, [4]=true, [5]=true}
local features, natural, pending, foreground = 0, nil, false, false
local sender, graphics, baseline
local function expanded() return features & 1 ~= 0 end
local function visible(slot) return slot >= 3 or features & (1 << slot) ~= 0 end
local function guarded() return visible(2) and enabled[2] end
local function frameChoice() return expanded() and selected or manual end
local function overrideFrame() return frameChoice() ~= 0 end

local function label(n)
    return n == UNLIMITED and "不限制" or tostring(n)
end

local function read(key)
    local value = tonumber(UE.UKismetSystemLibrary.GetConsoleVariableStringValue(key))
    if value and value >= 0 and value <= 65536 then return value end
    if value == -1 and (key == primaryKey or key == secondaryKey or key == widthKey) then return value end
end

local function send(key, value)
    if not (sender and graphics and foreground) then return end
    sender(graphics, key .. " " .. tostring(value))
end

local function ceiling()
    local requested = frameChoice()
    if requested == UNLIMITED then return 0 end
    if requested ~= 0 then return requested end
    return natural
end

-- The original menu only accepts 1..3. Keep its last valid setting intact for fallback.
local function applyFrame()
    if not (pending or guarded()) then return end
    local target = ceiling()
    if not target then return end
    local observed = read("t.MaxFPS")
    if not observed then return end
    -- A late attach may miss the game's first stock command.
    if not natural then natural = stock[tostring(math.tointeger(observed))] end
    if observed ~= target then send("t.MaxFPS", target) end
    pending = false
end

-- Take a snapshot once. Restore only keys changed here and still at our last applied value.
-- Preserve the assistant's render scale and individual manual height commands.
local function pin(key, target)
    local current = read(key)
    if current == nil then return end
    local entry = baseline[key]
    if not entry then
        entry = {original = current}
        baseline[key] = entry
    end
    if target == nil then target = math.max(100, entry.original) end
    if current ~= target then
        send(key, target)
        entry.written = target
    end
end

local function releaseKey(key, override)
    local entry = baseline[key]
    if not entry or not entry.written then return end
    local target = override and override > 0 and override or entry.original
    if entry.written ~= target and read(key) == entry.written then send(key, target) end
end

-- Presets can be reapplied after the Android startup retries have finished.
-- Replay explicit choices once on a preset or foreground change, without
-- pinning dynamic resolution when the in-game switch is off.
local function replay(key, target)
    if target == 0 then return end
    local current = read(key)
    if current ~= nil and current ~= target then send(key, target) end
end

local function applyResolution()
    local fixed = visible(1) and enabled[1]
    if resolutionPending then
        resolutionPending = false
        replay(widthKey, width)
        if not fixed then
            replay(primaryKey, primary)
            replay(secondaryKey, secondary)
        end
    end
    if fixed then
        baseline = baseline or {}
        pin("r.DynamicRes.OperationMode", 0)
        local maximum = read("r.DynamicRes.MaxScreenPercentage")
        if maximum and maximum < 100 then pin("r.DynamicRes.MaxScreenPercentage", 100) end
        if maximum then pin("r.DynamicRes.MinScreenPercentage", 100) end
        pin(primaryKey, primary > 0 and primary or nil)
        pin(secondaryKey, secondary > 0 and secondary or nil)
        if reserved & 1 == 0 then pin("r.CustomScreenPercentage", 0) end
        if reserved & 2 == 0 then pin("r.BaseHeightScreenPercentage", 0) end
    elseif baseline then
        -- Restore the range before re-enabling the engine's policy. A manual scale
        -- selected while the menu was active is newer than the initial snapshot.
        releaseKey("r.DynamicRes.MinScreenPercentage")
        releaseKey("r.DynamicRes.MaxScreenPercentage")
        releaseKey(primaryKey, primary)
        releaseKey(secondaryKey, secondary)
        if reserved & 1 == 0 then releaseKey("r.CustomScreenPercentage") end
        if reserved & 2 == 0 then releaseKey("r.BaseHeightScreenPercentage") end
        releaseKey("r.DynamicRes.OperationMode")
        baseline = nil
    end
end

local function apply()
    if not (foreground and sender and graphics) then return end
    applyFrame()
    applyResolution()
end

local function installGraphics(m)
    local process = m.ProcessCVarCommand
    if type(process) ~= "function" then return false end
    rawset(m, "ProcessCVarCommand", function(self, command, ...)
        if graphics ~= self then resolutionPending = true end
        sender, graphics = process, self
        if type(command) == "string" and (width > 0 or primary > 0 or secondary > 0) then
            local key = (command:match("^%s*([%w.]+)") or ""):lower()
            if key == "r.mobile.desiredresx" or key == "r.screenpercentage"
                or key == "r.secondaryscreenpercentage.gameviewport" then resolutionPending = true end
        end
        if type(command) == "string" and command:sub(1, 8):lower() == "t.maxfps" then
            local value = stock[command:match("^%S+%s+(%d+)%.?0*%s*$")]
            if value then resolutionPending = true end
            if value and (not natural or not guarded()) then natural = value end
            -- Follow normal re-application of graphics presets. Only the opt-in guard
            -- monitors an independent change of the actual frame cap between presets.
            if overrideFrame() then pending = true end
        end
        return process(self, command, ...)
    end)
    local teardown = m.OnUnInitialize
    if type(teardown) == "function" then
        rawset(m, "OnUnInitialize", function(self, ...)
            if graphics == self then graphics, sender = nil, nil end
            return teardown(self, ...)
        end)
    end
    return true
end

local function weakKeys() return setmetatable({}, {__mode="k"}) end
local lists, widgets = weakKeys(), weakKeys()
local busy = false
local function edit(f, ...)
    local previous = busy
    busy = true
    local ok = pcall(f, ...)
    busy = previous
    return ok
end

-- The stock widget caches generated options, including both the highlight and the radio dot.
local function mark(item, checked)
    local visibility = checked and UE.ESlateVisibility.SelfHitTestInvisible or UE.ESlateVisibility.Collapsed
    item.Image_Selected:SetVisibility(visibility)
    local dot = item.UMG_CheckBox:GetWidgetFromName("Img_Select")
    if dot then dot:SetVisibility(visibility) end
end

local function show(w, text)
    local box = w.ComboBox_Settings
    if box:GetSelectedOption() ~= text then box:SetSelectedOption(text) end
    local button = box:GetComboButtonWidget()
    if button then button.SPTextBlock_Option:SetText(text) end
    local state = widgets[w]
    if not state then return end
    local index = box:GetSelectedIndex()
    for item, option in pairs(state.items) do pcall(mark, item, index == option) end
end

local function frameOptions(w, state, rebuild)
    local box = w.ComboBox_Settings
    if rebuild then
        state.items = {}
        box:ClearOptions()
        for _, text in ipairs({"30", "45", "60"}) do box:AddOption(text) end
    end
    local extras = {}
    state.extras = extras
    if not expanded() then
        if rebuild and natural then show(w, label(natural)) end
        return
    end
    for _, n in ipairs(extended) do
        local text = label(n)
        extras[text] = n
        box:AddOption(text)
    end
    if selected ~= 0 then show(w, label(selected))
    elseif rebuild and natural then show(w, label(natural)) end
end

local function prepare(w, slot)
    local box = w.ComboBox_Settings
    local state = {slot=slot, items={}}
    if slot then
        local options = slot <= 2 and switches or jokes
        w.Txt_Title:SetText(titles[slot])
        widgets[w] = state
        box:ClearOptions()
        for _, text in ipairs(options) do box:AddOption(text) end
        show(w, options[enabled[slot] and 2 or 1])
    else
        if box:GetOptionCount() ~= 3 or box:GetOptionAtIndex(0) ~= "30"
           or box:GetOptionAtIndex(1) ~= "45" or box:GetOptionAtIndex(2) ~= "60" then return end
        natural = stock[box:GetSelectedOption()] or natural
        widgets[w] = state
        frameOptions(w, state, false)
    end
end

-- The controller keeps delegate handles by setting id. Give every added row a private slot
-- during binding and release. No extra id is passed to the game's settings store.
local bindings = {
    "ComBoxSelectionBind", "ComBoxOpenBind", "ComboBoxItemGeneratedBind",
    "ComboBoxItemHoverBind", "ComboBoxItemUnHoverBind", "ComboBoxItemClickedBind",
}
local function exchange(self, slot)
    for _, name in ipairs(bindings) do
        local t = self[name]
        if type(t) == "table" then t[FPS_ID], t[-slot] = t[-slot], t[FPS_ID] end
    end
end

local function withSlot(slot, f, self, ...)
    if not slot then return f(self, ...) end
    exchange(self, slot)
    local result = table.pack(pcall(f, self, ...))
    exchange(self, slot)
    if not result[1] then error(result[2], 0) end
    return table.unpack(result, 2, result.n)
end

local function slotOf(self, index)
    local list = lists[self]
    if list and list.map == self.SettingListIndex2ID and type(index) == "number"
        and index > list.count and list.map[index] == FPS_ID then
        return list.slots[index - list.count]
    end
end

local function append(self)
    local map, reverse, list = self.SettingListIndex2ID, self.SettingIDToIndex, self.List_Setting
    if not (map and reverse and list) then return end
    local index = reverse[FPS_ID]
    if not index or map[index] ~= FPS_ID then return end
    local count = list:GetEntryListNum()
    if count ~= #map or count > 75 or list:GetEntryClassIndex(index - 1) ~= 1 then return end
    local previous = lists[self]
    if previous and map == previous.map and count == previous.count + #previous.slots then return end
    local slots = {}
    lists[self] = {map=map, count=count, slots=slots}
    for slot = 1, #titles do
        if visible(slot) then
            slots[#slots+1] = slot
            map[count + #slots] = FPS_ID
            list:AddItem(1)
        end
    end
end

local function installMenu(m)
    local update, init, release = m.UpdateSettingList, m.OnListSettingEntryInitialized, m.OnListSettingEntryReleased
    local change, generate, opened = m.OnComboBoxSelectionChanged, m.OnComboBoxItemGenerated, m.OnComboBoxOpened
    if type(update) ~= "function" or type(init) ~= "function" or type(release) ~= "function"
        or type(change) ~= "function" or type(generate) ~= "function" or type(opened) ~= "function" then
        return false
    end
    rawset(m, "UpdateSettingList", function(self, ...)
        local result = table.pack(update(self, ...))
        pcall(append, self)
        return table.unpack(result, 1, result.n)
    end)
    local hidden = m.OnHidden
    if type(hidden) == "function" then
        rawset(m, "OnHidden", function(self, ...)
            local result = table.pack(hidden(self, ...))
            lists[self] = nil
            return table.unpack(result, 1, result.n)
        end)
    end
    rawset(m, "OnListSettingEntryInitialized", function(self, d, index, w, ...)
        local slot = slotOf(self, index + 1)
        local result = table.pack(withSlot(slot, init, self, d, index, w, ...))
        if self.SettingListIndex2ID and self.SettingListIndex2ID[index + 1] == FPS_ID then
            edit(prepare, w, slot)
        end
        return table.unpack(result, 1, result.n)
    end)
    rawset(m, "OnListSettingEntryReleased", function(self, d, index, w, ...)
        local state = widgets[w]
        widgets[w] = nil
        local slot = state and state.slot or slotOf(self, index + 1)
        return withSlot(slot, release, self, d, index, w, ...)
    end)
    rawset(m, "OnComboBoxItemGenerated", function(self, d, index, item, w, id, ...)
        if id ~= FPS_ID or not widgets[w] then return generate(self, d, index, item, w, id, ...) end
        local state = widgets[w]
        for old, option in pairs(state.items) do
            if option == index then state.items[old] = nil end
        end
        state.items[item] = index
        generate(self, d, index, item, w, id, ...)
        pcall(mark, item, index == w.ComboBox_Settings:GetSelectedIndex())
    end)
    rawset(m, "OnComboBoxOpened", function(self, d, open, w, id, ...)
        local state = widgets[w]
        if id == FPS_ID and state then
            if state.slot then return end
            if not open and self.ComboBoxLastSelectedIndex then
                self.ComboBoxLastSelectedIndex[id] = w.ComboBox_Settings:GetSelectedIndex()
            end
        end
        return opened(self, d, open, w, id, ...)
    end)
    rawset(m, "OnComboBoxSelectionChanged", function(self, d, text, w, index, initial, ...)
        local state = widgets[w]
        local slot = slotOf(self, index) or (state and state.slot)
        if slot then
            if initial or busy or not state or state.slot ~= slot or not visible(slot) then return end
            local options = slot <= 2 and switches or jokes
            if text ~= options[1] and text ~= options[2] then return end
            enabled[slot] = text == options[2]
            edit(show, w, text)
            if slot <= 2 then pcall(apply) end
            return
        end
        if state and state.extras and not initial then
            if busy or not text or text == "" then return end
            local value = state.extras[text]
            if value and expanded() then
                selected = value
                pending = true
                edit(show, w, text)
                pcall(apply)
                return
            elseif stock[text] then
                natural = stock[text]
                -- A native choice also cancels a previous extension when the stock id is unchanged.
                if expanded() then
                    pending = overrideFrame()
                    selected = 0
                end
                local result = table.pack(change(self, d, text, w, index, initial, ...))
                if widgets[w] == state then edit(show, w, text) end
                pcall(apply)
                return table.unpack(result, 1, result.n)
            else
                -- Drop stale notifications while a visible list switches profiles.
                return
            end
        end
        return change(self, d, text, w, index, initial, ...)
    end)
    return true
end

local directory = "Module/CommonSubModule/SubModule_GameSettingUI/Controller/c_UMG_Setting_Main"
local engine = "Global/GlobalSystem/GameSettingSystem/g_GraphicsSettingSystem"
local installed = weakKeys()
local function attach(name, install)
    local m = package.loaded[name]
    if type(m) == "table" and not installed[m] and install(m) then installed[m] = true end
end

-- The player can return from the assistant with the graphics page still open.
-- Let the game release and recreate its own entries so cached delegates stay paired.
local function refreshList(self, list)
    if self.SettingListIndex2ID == list.map and self.SettingIDToIndex[FPS_ID]
        and self.List_Setting:GetEntryListNum() == list.count + #list.slots then
        self:UpdateSettingList()
    end
end

-- Bits 0..7 retain the in-game choice even when hidden, 8,9 retain the switches.
-- Bits 10..17 report the current manual cap, never restore a previous file value.
return function(saved, profile)
    local _, main = coroutine.running()
    if not main or not package or not package.loaded then return -1 end
    if not selected then
        selected, manual = saved & 255, 0
        enabled[1], enabled[2] = saved & FIXED ~= 0, saved & GUARD ~= 0
    end
    if profile < 0 then foreground = false; return -1 end
    local previous, wasOverridden = features, overrideFrame()
    features = (profile >> 28) & 7
    local changed = previous ~ features
    -- An older assistant profile may contain both settings. The expanded
    -- menu owns the cap until the player switches back to manual control.
    local previousManual = manual
    manual = expanded() and 0 or (profile & 255)
    if changed & 1 ~= 0 or previousManual ~= manual then
        -- Switching to stock restores the game's last native setting once.
        pending = wasOverridden or overrideFrame()
    end
    if changed & 1 ~= 0 then
        for w, state in pairs(widgets) do
            if state.extras then edit(frameOptions, w, state, true) end
        end
    end
    if changed & 6 ~= 0 then
        for self, list in pairs(lists) do pcall(refreshList, self, list) end
    end
    local w, p, s = profile >> 32, (profile >> 8) & 511, (profile >> 17) & 511
    if w < 320 or w > 16384 then w = 0 end
    if not foreground or width ~= w or primary ~= p or secondary ~= s then resolutionPending = true end
    width, primary, secondary, reserved = w, p, s, (profile >> 26) & 3
    if not foreground and overrideFrame() then pending = true end
    foreground = true
    attach(engine, installGraphics)
    attach(directory .. "_StartUp", installMenu)
    attach(directory, installMenu)
    if not (graphics and sender) then return -1 end
    apply()
    return selected | (enabled[1] and FIXED or 0) | (enabled[2] and GUARD or 0) | (manual << 10)
end
