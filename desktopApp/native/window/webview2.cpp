// One WebView2 host per verification. The caller supplies a dedicated thread and
// keeps the two JNA callbacks alive until the message loop returns.
#define NOMINMAX
#include <windows.h>
#include <wrl/client.h>
#include <WebView2.h>
#include <new>

namespace {
using Microsoft::WRL::ComPtr;
using EnvironmentReady = ICoreWebView2CreateCoreWebView2EnvironmentCompletedHandler;
using ControllerReady = ICoreWebView2CreateCoreWebView2ControllerCompletedHandler;
using Signal = int (*)();

struct Host final : EnvironmentReady, ControllerReady {
    LONG references = 1;
    HWND window = nullptr;
    ComPtr<ICoreWebView2Controller> controller;
    const wchar_t *profile;
    const wchar_t *url;
    Signal ready;
    Signal stopped;
    bool done = false;

    HRESULT STDMETHODCALLTYPE QueryInterface(REFIID id, void **out) override {
        if (!out) return E_POINTER;
        if (id == IID_IUnknown || id == IID_ICoreWebView2CreateCoreWebView2EnvironmentCompletedHandler)
            *out = static_cast<EnvironmentReady *>(this);
        else if (id == IID_ICoreWebView2CreateCoreWebView2ControllerCompletedHandler)
            *out = static_cast<ControllerReady *>(this);
        else {
            *out = nullptr;
            return E_NOINTERFACE;
        }
        AddRef();
        return S_OK;
    }

    ULONG STDMETHODCALLTYPE AddRef() override { return InterlockedIncrement(&references); }
    ULONG STDMETHODCALLTYPE Release() override {
        const auto left = InterlockedDecrement(&references);
        if (!left) delete this;
        return left;
    }

    // Runtime policy can override the requested user data folder. Never open
    // verification in another profile, or delete anything in that profile.
    bool usesPrivateFolder(ICoreWebView2Environment *env) const {
        ComPtr<ICoreWebView2Environment7> env7;
        if (FAILED(env->QueryInterface(IID_ICoreWebView2Environment7, (void **)env7.GetAddressOf()))) return false;
        LPWSTR actual = nullptr;
        const auto hr = env7->get_UserDataFolder(&actual);
        const bool matches = SUCCEEDED(hr) && actual && _wcsicmp(profile, actual) == 0;
        CoTaskMemFree(actual);
        return matches;
    }

    HRESULT STDMETHODCALLTYPE Invoke(HRESULT hr, ICoreWebView2Environment *env) override {
        if (done) return S_OK;
        if (FAILED(hr) || !env || stopped() || !usesPrivateFolder(env) ||
            FAILED(env->CreateCoreWebView2Controller(window, this))) done = true;
        return S_OK;
    }

    HRESULT resize() {
        RECT bounds{};
        GetClientRect(window, &bounds);
        return controller->put_Bounds(bounds);
    }

    HRESULT STDMETHODCALLTYPE Invoke(HRESULT hr, ICoreWebView2Controller *created) override {
        if (done) return S_OK;
        controller = created;
        ComPtr<ICoreWebView2> view;
        // Leave NewWindowRequested to WebView2. Its popup keeps window.opener
        // and can post the result back to the original loopback page.
        if (FAILED(hr) || !controller || stopped() || FAILED(resize()) ||
            FAILED(controller->get_CoreWebView2(&view)) || !view ||
            FAILED(controller->put_IsVisible(TRUE)) || FAILED(view->Navigate(url)) || !ready()) {
            done = true;
            return S_OK;
        }
        ShowWindow(window, SW_SHOWNORMAL);
        controller->MoveFocus(COREWEBVIEW2_MOVE_FOCUS_REASON_PROGRAMMATIC);
        return S_OK;
    }

    static LRESULT CALLBACK procedure(HWND hwnd, UINT msg, WPARAM w, LPARAM l) {
        auto *host = reinterpret_cast<Host *>(GetWindowLongPtrW(hwnd, GWLP_USERDATA));
        if (host && !host->done) {
            if (msg == WM_CLOSE) {
                host->done = true;
                return 0;
            }
            if (host->controller) {
                if (msg == WM_SIZE && w != SIZE_MINIMIZED) host->resize();
                if (msg == WM_MOVE) host->controller->NotifyParentWindowPositionChanged();
                if (msg == WM_SETFOCUS) host->controller->MoveFocus(COREWEBVIEW2_MOVE_FOCUS_REASON_PROGRAMMATIC);
            }
        }
        return DefWindowProcW(hwnd, msg, w, l);
    }

    void run(HMODULE loader, const wchar_t *title) {
        auto create = reinterpret_cast<decltype(&CreateCoreWebView2EnvironmentWithOptions)>(
            GetProcAddress(loader, "CreateCoreWebView2EnvironmentWithOptions"));
        if (!create || stopped()) return;
        WNDCLASSW wc{};
        wc.lpfnWndProc = procedure;
        wc.hInstance = GetModuleHandleW(nullptr);
        wc.hCursor = LoadCursorW(nullptr, MAKEINTRESOURCEW(32512));
        wc.lpszClassName = L"LayaWebView2Verification";
        if (!RegisterClassW(&wc) && GetLastError() != ERROR_CLASS_ALREADY_EXISTS) return;
        window = CreateWindowExW(0, wc.lpszClassName, title, WS_OVERLAPPEDWINDOW,
            CW_USEDEFAULT, CW_USEDEFAULT, 560, 540, nullptr, nullptr, wc.hInstance, nullptr);
        if (!window) return;
        SetWindowLongPtrW(window, GWLP_USERDATA, reinterpret_cast<LONG_PTR>(this));
        // Wake periodically even if startup never calls back or the window is idle.
        if (SetTimer(window, 1, 100, nullptr) && SUCCEEDED(create(nullptr, profile, nullptr, this))) {
            MSG message{};
            while (!done && GetMessageW(&message, nullptr, 0, 0) > 0) {
                if (message.hwnd == window && message.message == WM_TIMER && stopped()) break;
                TranslateMessage(&message);
                DispatchMessageW(&message);
            }
        }
        // A late COM completion can still own the host. Disarm it before
        // releasing the controller and the caller's strings and callbacks.
        done = true;
        if (controller) {
            controller->Close();
            controller.Reset();
        }
        DestroyWindow(window);
    }
};
}

extern "C" __declspec(dllexport) void laya_webview2_show(
    const wchar_t *loaderPath, const wchar_t *title, const wchar_t *url, const wchar_t *profile,
    Signal ready, Signal stopped) {
    HMODULE loader = LoadLibraryExW(loaderPath, nullptr, LOAD_LIBRARY_SEARCH_DLL_LOAD_DIR | LOAD_LIBRARY_SEARCH_SYSTEM32);
    if (!loader) return;
    if (SUCCEEDED(CoInitializeEx(nullptr, COINIT_APARTMENTTHREADED))) {
        auto *host = new (std::nothrow) Host;
        if (host) {
            host->url = url;
            host->profile = profile;
            host->ready = ready;
            host->stopped = stopped;
            host->run(loader, title);
            host->Release();
        }
        CoUninitialize();
    }
    FreeLibrary(loader);
}
