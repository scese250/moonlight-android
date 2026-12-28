#define WIN32_LEAN_AND_MEAN
#define UNICODE
#define _UNICODE

#include <winsock2.h>
#include <ws2tcpip.h>
#include <windows.h>
#include <shellapi.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <wchar.h>
#include <ctype.h>

#define DEFAULT_PORT 47999
#define WM_TRAYICON (WM_USER + 1)
#define ID_TRAY_STATUS 1001
#define ID_TRAY_AUTOSTART 1002
#define ID_TRAY_PAUSE 1003
#define ID_TRAY_EXIT 1004
#define REG_RUN_PATH L"Software\\Microsoft\\Windows\\CurrentVersion\\Run"
#define REG_RUN_NAME L"ArtemisWatcher"

static volatile LONG g_running = 1;
static volatile LONG g_paused = 0;
static int g_port = DEFAULT_PORT;
static int g_console_mode = 0;
static HWND g_hwnd = NULL;
static NOTIFYICONDATAW g_nid;
static SOCKET g_listen_sock = INVALID_SOCKET;
static CRITICAL_SECTION g_state_cs;
static char g_last_exe[260] = "";
static char g_last_title[512] = "";

static void json_escape(const char *src, char *dst, size_t dst_size) {
    size_t j = 0;
    for (size_t i = 0; src[i] != '\0' && j + 2 < dst_size; i++) {
        unsigned char c = (unsigned char)src[i];
        if (c == '"' || c == '\\') {
            dst[j++] = '\\';
            dst[j++] = (char)c;
        } else if (c == '\b') {
            dst[j++] = '\\';
            dst[j++] = 'b';
        } else if (c == '\f') {
            dst[j++] = '\\';
            dst[j++] = 'f';
        } else if (c == '\n') {
            dst[j++] = '\\';
            dst[j++] = 'n';
        } else if (c == '\r') {
            dst[j++] = '\\';
            dst[j++] = 'r';
        } else if (c == '\t') {
            dst[j++] = '\\';
            dst[j++] = 't';
        } else if (c < 0x20) {
            continue;
        } else {
            dst[j++] = (char)c;
        }
    }
    dst[j] = '\0';
}

static void to_lower_ascii(char *s) {
    for (; *s; s++) {
        *s = (char)tolower((unsigned char)*s);
    }
}

static int get_exe_and_title_for_hwnd(HWND hwnd, char *exe_out, size_t exe_size, char *title_out, size_t title_size) {
    exe_out[0] = '\0';
    title_out[0] = '\0';
    if (!hwnd) {
        return 0;
    }

    DWORD pid = 0;
    GetWindowThreadProcessId(hwnd, &pid);
    if (pid == 0) {
        return 0;
    }

    HANDLE proc = OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, FALSE, pid);
    if (proc) {
        wchar_t full_path[1024];
        DWORD path_len = 1024;
        if (QueryFullProcessImageNameW(proc, 0, full_path, &path_len)) {
            wchar_t *base = wcsrchr(full_path, L'\\');
            wchar_t *slash = wcsrchr(full_path, L'/');
            if (slash && (!base || slash > base)) {
                base = slash;
            }
            const wchar_t *name = base ? (base + 1) : full_path;
            WideCharToMultiByte(CP_UTF8, 0, name, -1, exe_out, (int)exe_size, NULL, NULL);
            to_lower_ascii(exe_out);
        }
        CloseHandle(proc);
    }

    if (exe_out[0] == '\0') {
        return 0;
    }

    wchar_t title_w[512];
    int len = GetWindowTextW(hwnd, title_w, 512);
    if (len > 0) {
        WideCharToMultiByte(CP_UTF8, 0, title_w, -1, title_out, (int)title_size, NULL, NULL);
    }
    return 1;
}

typedef struct {
    char exe[260];
    char title[512];
} AppEntry;

typedef struct {
    AppEntry items[64];
    int count;
} AppList;

static BOOL CALLBACK enum_windows_cb(HWND hwnd, LPARAM lparam) {
    AppList *list = (AppList *)lparam;
    if (list->count >= 64) {
        return FALSE;
    }
    if (!IsWindowVisible(hwnd)) {
        return TRUE;
    }
    if (GetWindowTextLengthW(hwnd) == 0) {
        return TRUE;
    }

    char exe[260];
    char title[512];
    if (!get_exe_and_title_for_hwnd(hwnd, exe, sizeof(exe), title, sizeof(title))) {
        return TRUE;
    }
    if (strcmp(exe, "artemis_watcher.exe") == 0) {
        return TRUE;
    }

    for (int i = 0; i < list->count; i++) {
        if (strcmp(list->items[i].exe, exe) == 0 && strcmp(list->items[i].title, title) == 0) {
            return TRUE;
        }
    }

    strncpy(list->items[list->count].exe, exe, sizeof(list->items[list->count].exe) - 1);
    list->items[list->count].exe[sizeof(list->items[list->count].exe) - 1] = '\0';
    strncpy(list->items[list->count].title, title, sizeof(list->items[list->count].title) - 1);
    list->items[list->count].title[sizeof(list->items[list->count].title) - 1] = '\0';
    list->count++;
    return TRUE;
}

static void send_http_json(SOCKET client, const char *status, const char *body) {
    char header[512];
    size_t body_len = strlen(body);
    int hlen = snprintf(
        header,
        sizeof(header),
        "HTTP/1.1 %s\r\n"
        "Content-Type: application/json; charset=utf-8\r\n"
        "Content-Length: %zu\r\n"
        "Access-Control-Allow-Origin: *\r\n"
        "Connection: close\r\n\r\n",
        status,
        body_len
    );
    send(client, header, hlen, 0);
    send(client, body, (int)body_len, 0);
}

static void handle_client(SOCKET client) {
    char req[2048];
    int received = recv(client, req, sizeof(req) - 1, 0);
    if (received <= 0) {
        closesocket(client);
        return;
    }
    req[received] = '\0';

    if (strncmp(req, "GET /health", 11) == 0) {
        send_http_json(client, "200 OK", "{\"ok\":true}");
    } else if (strncmp(req, "GET /active-app", 15) == 0) {
        if (InterlockedCompareExchange(&g_paused, 0, 0)) {
            send_http_json(client, "200 OK", "{\"exe\":\"\",\"title\":\"\",\"paused\":true}");
        } else {
            char exe[260] = "";
            char title[512] = "";
            HWND fg = GetForegroundWindow();
            get_exe_and_title_for_hwnd(fg, exe, sizeof(exe), title, sizeof(title));

            EnterCriticalSection(&g_state_cs);
            strncpy(g_last_exe, exe, sizeof(g_last_exe) - 1);
            strncpy(g_last_title, title, sizeof(g_last_title) - 1);
            LeaveCriticalSection(&g_state_cs);

            char esc_exe[520];
            char esc_title[1024];
            json_escape(exe, esc_exe, sizeof(esc_exe));
            json_escape(title, esc_title, sizeof(esc_title));

            char body[1800];
            snprintf(body, sizeof(body), "{\"exe\":\"%s\",\"title\":\"%s\"}", esc_exe, esc_title);
            send_http_json(client, "200 OK", body);
        }
    } else if (strncmp(req, "GET /running-apps", 17) == 0) {
        AppList *list = (AppList *)calloc(1, sizeof(AppList));
        if (!list) {
            send_http_json(client, "500 Internal Server Error", "{\"apps\":[]}");
            closesocket(client);
            return;
        }
        EnumWindows(enum_windows_cb, (LPARAM)list);

        size_t buf_cap = 16384;
        char *body = (char *)malloc(buf_cap);
        if (!body) {
            free(list);
            send_http_json(client, "500 Internal Server Error", "{\"apps\":[]}");
            closesocket(client);
            return;
        }
        size_t pos = 0;
        pos += (size_t)snprintf(body + pos, buf_cap - pos, "{\"apps\":[");
        for (int i = 0; i < list->count; i++) {
            char esc_exe[520];
            char esc_title[1024];
            json_escape(list->items[i].exe, esc_exe, sizeof(esc_exe));
            json_escape(list->items[i].title, esc_title, sizeof(esc_title));
            if (pos + strlen(esc_exe) + strlen(esc_title) + 64 >= buf_cap) {
                break;
            }
            pos += (size_t)snprintf(
                body + pos,
                buf_cap - pos,
                "%s{\"exe\":\"%s\",\"title\":\"%s\"}",
                i > 0 ? "," : "",
                esc_exe,
                esc_title
            );
        }
        snprintf(body + pos, buf_cap - pos, "]}");
        send_http_json(client, "200 OK", body);
        free(body);
        free(list);
    } else {
        send_http_json(client, "404 Not Found", "{\"error\":\"not_found\"}");
    }

    closesocket(client);
}

static DWORD WINAPI server_thread_proc(LPVOID param) {
    (void)param;
    WSADATA wsa;
    if (WSAStartup(MAKEWORD(2, 2), &wsa) != 0) {
        return 1;
    }

    g_listen_sock = socket(AF_INET, SOCK_STREAM, IPPROTO_TCP);
    if (g_listen_sock == INVALID_SOCKET) {
        WSACleanup();
        return 1;
    }

    int opt = 1;
    setsockopt(g_listen_sock, SOL_SOCKET, SO_REUSEADDR, (const char *)&opt, sizeof(opt));

    struct sockaddr_in addr;
    memset(&addr, 0, sizeof(addr));
    addr.sin_family = AF_INET;
    addr.sin_addr.s_addr = htonl(INADDR_ANY);
    addr.sin_port = htons((u_short)g_port);

    if (bind(g_listen_sock, (struct sockaddr *)&addr, sizeof(addr)) == SOCKET_ERROR) {
        closesocket(g_listen_sock);
        g_listen_sock = INVALID_SOCKET;
        WSACleanup();
        return 1;
    }

    if (listen(g_listen_sock, 8) == SOCKET_ERROR) {
        closesocket(g_listen_sock);
        g_listen_sock = INVALID_SOCKET;
        WSACleanup();
        return 1;
    }

    if (g_console_mode) {
        printf("Artemis Watcher listening on port %d\n", g_port);
        fflush(stdout);
    }

    while (InterlockedCompareExchange(&g_running, 0, 0)) {
        SOCKET client = accept(g_listen_sock, NULL, NULL);
        if (client == INVALID_SOCKET) {
            if (!InterlockedCompareExchange(&g_running, 0, 0)) {
                break;
            }
            continue;
        }
        DWORD timeout_ms = 2000;
        setsockopt(client, SOL_SOCKET, SO_RCVTIMEO, (const char *)&timeout_ms, sizeof(timeout_ms));
        setsockopt(client, SOL_SOCKET, SO_SNDTIMEO, (const char *)&timeout_ms, sizeof(timeout_ms));
        handle_client(client);
    }

    if (g_listen_sock != INVALID_SOCKET) {
        closesocket(g_listen_sock);
        g_listen_sock = INVALID_SOCKET;
    }
    WSACleanup();
    return 0;
}

static int is_autostart_enabled(void) {
    HKEY key;
    if (RegOpenKeyExW(HKEY_CURRENT_USER, REG_RUN_PATH, 0, KEY_READ, &key) != ERROR_SUCCESS) {
        return 0;
    }
    DWORD type = 0;
    DWORD size = 0;
    LONG res = RegQueryValueExW(key, REG_RUN_NAME, NULL, &type, NULL, &size);
    RegCloseKey(key);
    return (res == ERROR_SUCCESS && (type == REG_SZ || type == REG_EXPAND_SZ) && size > 0);
}

static void toggle_autostart(void) {
    HKEY key;
    if (RegCreateKeyExW(HKEY_CURRENT_USER, REG_RUN_PATH, 0, NULL, 0, KEY_WRITE, NULL, &key, NULL) != ERROR_SUCCESS) {
        return;
    }
    if (is_autostart_enabled()) {
        RegDeleteValueW(key, REG_RUN_NAME);
    } else {
        wchar_t exe_path[1024];
        DWORD len = GetModuleFileNameW(NULL, exe_path, 1024);
        if (len > 0 && len < 1024) {
            wchar_t value[1040];
            swprintf(value, 1040, L"\"%ls\"", exe_path);
            RegSetValueExW(key, REG_RUN_NAME, 0, REG_SZ, (const BYTE *)value, (DWORD)((wcslen(value) + 1) * sizeof(wchar_t)));
        }
    }
    RegCloseKey(key);
}

static void show_tray_menu(HWND hwnd) {
    HMENU menu = CreatePopupMenu();
    if (!menu) {
        return;
    }

    char last_exe_copy[260];
    EnterCriticalSection(&g_state_cs);
    strncpy(last_exe_copy, g_last_exe, sizeof(last_exe_copy) - 1);
    last_exe_copy[sizeof(last_exe_copy) - 1] = '\0';
    LeaveCriticalSection(&g_state_cs);

    wchar_t status_w[320];
    if (last_exe_copy[0] != '\0') {
        wchar_t exe_w[260];
        MultiByteToWideChar(CP_UTF8, 0, last_exe_copy, -1, exe_w, 260);
        swprintf(status_w, 320, L"Activa: %ls (:%d)", exe_w, g_port);
    } else {
        swprintf(status_w, 320, L"Escuchando en :%d", g_port);
    }

    AppendMenuW(menu, MF_STRING | MF_GRAYED, ID_TRAY_STATUS, status_w);
    AppendMenuW(menu, MF_SEPARATOR, 0, NULL);
    AppendMenuW(menu, MF_STRING | (is_autostart_enabled() ? MF_CHECKED : 0), ID_TRAY_AUTOSTART, L"Iniciar con Windows");
    AppendMenuW(menu, MF_STRING | (InterlockedCompareExchange(&g_paused, 0, 0) ? MF_CHECKED : 0), ID_TRAY_PAUSE, L"Pausar deteccion");
    AppendMenuW(menu, MF_SEPARATOR, 0, NULL);
    AppendMenuW(menu, MF_STRING, ID_TRAY_EXIT, L"Salir");

    POINT pt;
    GetCursorPos(&pt);
    SetForegroundWindow(hwnd);
    TrackPopupMenu(menu, TPM_RIGHTBUTTON | TPM_BOTTOMALIGN, pt.x, pt.y, 0, hwnd, NULL);
    DestroyMenu(menu);
}

static LRESULT CALLBACK wnd_proc(HWND hwnd, UINT msg, WPARAM wparam, LPARAM lparam) {
    if (msg == WM_TRAYICON) {
        if (LOWORD(lparam) == WM_RBUTTONUP || LOWORD(lparam) == WM_LBUTTONUP) {
            show_tray_menu(hwnd);
        }
        return 0;
    }
    if (msg == WM_COMMAND) {
        switch (LOWORD(wparam)) {
            case ID_TRAY_AUTOSTART:
                toggle_autostart();
                break;
            case ID_TRAY_PAUSE:
                InterlockedExchange(&g_paused, InterlockedCompareExchange(&g_paused, 0, 0) ? 0 : 1);
                break;
            case ID_TRAY_EXIT:
                PostMessageW(hwnd, WM_CLOSE, 0, 0);
                break;
        }
        return 0;
    }
    if (msg == WM_CLOSE) {
        InterlockedExchange(&g_running, 0);
        if (g_listen_sock != INVALID_SOCKET) {
            closesocket(g_listen_sock);
            g_listen_sock = INVALID_SOCKET;
        }
        Shell_NotifyIconW(NIM_DELETE, &g_nid);
        DestroyWindow(hwnd);
        return 0;
    }
    if (msg == WM_DESTROY) {
        PostQuitMessage(0);
        return 0;
    }
    return DefWindowProcW(hwnd, msg, wparam, lparam);
}

static void parse_args(int argc, wchar_t **argv) {
    for (int i = 1; i < argc; i++) {
        if (wcscmp(argv[i], L"--console") == 0) {
            g_console_mode = 1;
        } else if (wcscmp(argv[i], L"--port") == 0 && i + 1 < argc) {
            int p = _wtoi(argv[++i]);
            if (p > 0 && p <= 65535) {
                g_port = p;
            }
        }
    }
}

int WINAPI WinMain(HINSTANCE hinstance, HINSTANCE hprev, LPSTR cmdline, int showcmd) {
    (void)hprev;
    (void)cmdline;
    (void)showcmd;

    int argc = 0;
    wchar_t **argv = CommandLineToArgvW(GetCommandLineW(), &argc);
    if (argv) {
        parse_args(argc, argv);
        LocalFree(argv);
    }

    InitializeCriticalSection(&g_state_cs);

    WNDCLASSW wc;
    memset(&wc, 0, sizeof(wc));
    wc.lpfnWndProc = wnd_proc;
    wc.hInstance = hinstance;
    wc.lpszClassName = L"ArtemisWatcherTrayClass";
    RegisterClassW(&wc);

    g_hwnd = CreateWindowExW(
        0,
        wc.lpszClassName,
        L"Artemis Watcher",
        0,
        0, 0, 0, 0,
        HWND_MESSAGE,
        NULL,
        hinstance,
        NULL
    );

    memset(&g_nid, 0, sizeof(g_nid));
    g_nid.cbSize = sizeof(g_nid);
    g_nid.hWnd = g_hwnd;
    g_nid.uID = 1;
    g_nid.uFlags = NIF_ICON | NIF_MESSAGE | NIF_TIP;
    g_nid.uCallbackMessage = WM_TRAYICON;
    g_nid.hIcon = LoadIconW(NULL, IDI_APPLICATION);
    wcscpy(g_nid.szTip, L"Artemis Watcher");
    Shell_NotifyIconW(NIM_ADD, &g_nid);

    HANDLE server_thread = CreateThread(NULL, 0, server_thread_proc, NULL, 0, NULL);

    MSG msg;
    while (GetMessageW(&msg, NULL, 0, 0) > 0) {
        TranslateMessage(&msg);
        DispatchMessageW(&msg);
    }

    InterlockedExchange(&g_running, 0);
    if (g_listen_sock != INVALID_SOCKET) {
        closesocket(g_listen_sock);
        g_listen_sock = INVALID_SOCKET;
    }
    if (server_thread) {
        WaitForSingleObject(server_thread, 2000);
        CloseHandle(server_thread);
    }
    DeleteCriticalSection(&g_state_cs);
    return 0;
}
