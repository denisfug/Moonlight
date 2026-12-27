// libmpv loaded at run time: the app opens even without the DLL (video and online music are then off),
// and the build needs only the headers (third_party/mpv, ISC licence).
#pragma once
#include <mpv/client.h>
#include <mpv/render.h>

#include <string>

namespace ml::win {

struct Mpv {
    decltype(&mpv_create) create = nullptr;
    decltype(&mpv_initialize) initialize = nullptr;
    decltype(&mpv_terminate_destroy) terminate_destroy = nullptr;
    decltype(&mpv_set_option_string) set_option_string = nullptr;
    decltype(&mpv_command) command = nullptr;
    decltype(&mpv_command_async) command_async = nullptr;
    decltype(&mpv_set_property_async) set_property_async = nullptr;
    decltype(&mpv_get_property) get_property = nullptr;
    decltype(&mpv_wait_event) wait_event = nullptr;
    decltype(&mpv_wakeup) wakeup = nullptr;
    decltype(&mpv_error_string) error_string = nullptr;
    decltype(&mpv_request_log_messages) request_log_messages = nullptr;
    decltype(&mpv_render_context_create) render_context_create = nullptr;
    decltype(&mpv_render_context_update) render_context_update = nullptr;
    decltype(&mpv_render_context_render) render_context_render = nullptr;
    decltype(&mpv_render_context_free) render_context_free = nullptr;
    std::string error;   // "" = loaded
    bool ok() const { return error.empty(); }
};

const Mpv &mpvLib();   // loads on first use

// Folder of the program (libmpv sits next to it), UTF-8.
std::string programDir();

}  // namespace ml::win
