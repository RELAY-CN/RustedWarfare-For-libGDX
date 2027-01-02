// libRocket 1.3 使用引用计数、非预乘颜色和带纹理的编译几何，JNI 边界由 RmlBridge 统一管理。
struct Session final : Bridge {
    struct Geometry {
        uintptr_t mesh;
        Rml::TextureHandle texture;
    };
    float density = 1;
    std::set<jchar> characters;

    void setup(JNIEnv* e, jobject cb, jbyteArray bytes, int width, int height, float scale) {
        initialize(e, cb, bytes);
        if (failed) return;
        Rocket::Controls::Initialise();
        if (!Rml::FontDatabase::LoadFontFace(Rml::FontDatabase::FreeType, font.data(), static_cast<int>(font.size()),
                "Droid Sans Fallback", Rml::Font::STYLE_NORMAL, Rml::Font::WEIGHT_NORMAL)) {
            throw std::runtime_error("libRocket font loading failed");
        }
        density = scale;
        context = Rml::CreateContext("rw-librocket", Rml::Vector2i(width, height));
        if (!context) throw std::runtime_error("libRocket context creation failed");
    }

    ~Session() override {
        if (context) context->RemoveReference();
        shutdown();
        scriptInstancer.RemoveReference();
    }

    void loadDocument(const Rml::String& path) {
        if (document) {
            context->ProcessMouseMove(-1, -1, 0);
            context->ProcessMouseButtonUp(0, 0);
            document->Close();
            document = nullptr;
            context->Update();
            // 同一路径的移动样式随视口变化，缓存不能跨文档沿用。
            Rml::Factory::ClearStyleSheetCache();
            characters.clear();
        }
        document = context->LoadDocument(path);
        if (!document) throw std::runtime_error("libRocket document loading failed");
        // Show 后仍由 Context 持有一个引用；重载与退出只释放各自拥有的引用。
        document->Show();
        document->RemoveReference();
        context->Update();
    }

    void includeCharacters(JNIEnv* e, jstring value) {
        if (!value || !document) return;
        // libRocket 只烘焙 font-charset 中列出的字形，默认只有 ASCII。按实际菜单文本扩充。
        std::vector<jchar> text(static_cast<size_t>(e->GetStringLength(value)));
        if (!text.empty()) e->GetStringRegion(value, 0, static_cast<jsize>(text.size()), text.data());
        if (capture()) return;
        const auto before = characters.size();
        for (auto c : text) {
            if (c > 126 && c < 0xfffe && (c < 0xd800 || c > 0xdfff)) characters.insert(c);
        }
        if (before == characters.size()) return;
        Rml::String ranges = "U+0020-007E";
        for (auto c : characters) {
            char range[9];
            std::snprintf(range, sizeof(range), ",U+%04X", static_cast<unsigned>(c));
            ranges += range;
        }
        document->SetProperty("font-charset", ranges);
    }

    void resize(int w, int h, float scale) {
        density = scale;
        context->SetDimensions(Rml::Vector2i(w, h));
    }

    void sizeButtons(Rml::Element& page) {
        // 旧引擎会把 inline-block 的 auto 设为整行宽度。用实际字形宽度实现安卓按钮的 wrap_content。
        Rml::ElementList buttons;
        page.GetElementsByClassName(buttons, "button");
        for (auto* button : buttons) {
            if (button->GetNumChildren() != 1) continue;
            auto* text = dynamic_cast<Rml::ElementText*>(button->GetChild(0));
            if (!text) continue;
            const int width = Rml::ElementUtilities::GetStringWidth(button, text->GetText());
            const float padding = button->ResolveProperty("padding-left", 0) + button->ResolveProperty("padding-right", 0);
            const float minimum = std::max(0.f, button->ResolveProperty("min-width", 0) - padding);
            button->SetProperty("min-width", Rml::String(32, "%.0fpx", minimum));
            button->SetProperty("width", Rml::String(32, "%dpx", width));
        }
    }

    bool scroll(float delta) {
        // 旧版 ProcessMouseWheel 只接收整数刻度。逐指针位置查找可滚动的父容器，保留触摸距离。
        for (auto* element = context->GetHoverElement(); element; element = element->GetParentNode()) {
            if (element->GetScrollHeight() > element->GetClientHeight()) {
                element->SetScrollTop(element->GetScrollTop() + delta * 80.f * density);
                return true;
            }
        }
        return false;
    }

    float GetElapsedTime() override {
        return std::chrono::duration<float>(std::chrono::steady_clock::now() - start).count();
    }
    void ActivateKeyboard() override { call(keyboard, static_cast<jboolean>(true)); }
    void SetScissorRegion(int x, int y, int w, int h) override { call(scissor, x, y, w, h); }

    Rml::CompiledGeometryHandle CompileGeometry(Rml::Vertex* vertices, int count, int* indices, int indexCount,
                                                 Rml::TextureHandle texture) override {
        if (count <= 0 || indexCount <= 0) return 0;
        const auto mesh = compileMesh(vertices, count, indices, indexCount);
        if (!mesh) return 0;
        return reinterpret_cast<uintptr_t>(new Geometry{mesh, texture});
    }

    void RenderCompiledGeometry(Rml::CompiledGeometryHandle handle, const Rml::Vector2f& position) override {
        const auto& geometry = *reinterpret_cast<const Geometry*>(handle);
        call(render, static_cast<jlong>(geometry.mesh), position.x, position.y, static_cast<jlong>(geometry.texture));
    }

    void ReleaseCompiledGeometry(Rml::CompiledGeometryHandle handle) override {
        std::unique_ptr<Geometry> geometry(reinterpret_cast<Geometry*>(handle));
        call(releaseGeometry, static_cast<jlong>(geometry->mesh));
    }

    void RenderGeometry(Rml::Vertex* vertices, int count, int* indices, int indexCount, Rml::TextureHandle texture,
                        const Rml::Vector2f& position) override {
        const auto handle = CompileGeometry(vertices, count, indices, indexCount, texture);
        if (!handle) return;
        RenderCompiledGeometry(handle, position);
        ReleaseCompiledGeometry(handle);
    }

    bool LoadTexture(Rml::TextureHandle& handle, Rml::Vector2i& size, const Rml::String& path) override {
        unsigned top, bottom;
        if (std::sscanf(path.CString(), "rw-mobile/gradient-%8x-%8x", &top, &bottom) == 2) {
            // RCSS 的 RGBA 端点交给同一条预乘上传路径，线性采样完成行背景的垂直渐变。
            size = {1, 2};
            Rml::byte pixels[8];
            for (int channel = 0; channel < 4; ++channel) {
                const int shift = (3 - channel) * 8;
                pixels[channel] = static_cast<Rml::byte>(top >> shift);
                pixels[channel + 4] = static_cast<Rml::byte>(bottom >> shift);
            }
            return GenerateTexture(handle, pixels, size);
        }
        handle = loadImage(size, path);
        return handle != 0;
    }

    bool GenerateTexture(Rml::TextureHandle& handle, const Rml::byte* pixels, const Rml::Vector2i& size) override {
        if (size.x <= 0 || size.y <= 0 || static_cast<int64_t>(size.x) * size.y > std::numeric_limits<jsize>::max() / 4) {
            throw std::invalid_argument("Invalid libRocket texture dimensions");
        }
        const size_t length = static_cast<size_t>(size.x) * size.y * 4;
        std::vector<Rml::byte> rgba(pixels, pixels + length);
        for (size_t offset = 0; offset < length; offset += 4) {
            for (size_t channel = 0; channel < 3; ++channel) {
                auto& color = rgba[offset + channel];
                color = static_cast<Rml::byte>((color * rgba[offset + 3] + 127) / 255);
            }
        }
        handle = uploadImage(rgba.data(), length, size);
        return handle != 0;
    }
};
