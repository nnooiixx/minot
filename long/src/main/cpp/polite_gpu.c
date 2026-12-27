#define CL_TARGET_OPENCL_VERSION 300
#include <CL/cl.h>
#include <string.h>

/* Extension cl_qcom_priority_hint : absente des en-têtes de Khronos. */
#define CL_CONTEXT_PRIORITY_HINT_QCOM 0x40C9
#define CL_PRIORITY_HINT_LOW_QCOM 0x40CC

typedef void (CL_CALLBACK *notify_fn)(const char *, const void *, size_t, void *);
cl_context __real_clCreateContext(const cl_context_properties *, cl_uint, const cl_device_id *, notify_fn, void *, cl_int *);

/* Même GPU pour l’écran et pour le modèle : sans cette demande, un long calcul fait sauter des images. */
cl_context __wrap_clCreateContext(const cl_context_properties *given, cl_uint count, const cl_device_id *devices, notify_fn notify, void *data, cl_int *error) {
    char known[16384] = "";
    size_t size = 0;
    if (count > 0 && clGetDeviceInfo(devices[0], CL_DEVICE_EXTENSIONS, sizeof(known) - 1, known, &size) == CL_SUCCESS && strstr(known, "cl_qcom_priority_hint")) {
        cl_context_properties all[16];
        int n = 0;
        while (given && given[n] && n < 12) { all[n] = given[n]; all[n + 1] = given[n + 1]; n += 2; }
        all[n] = CL_CONTEXT_PRIORITY_HINT_QCOM; all[n + 1] = CL_PRIORITY_HINT_LOW_QCOM; all[n + 2] = 0;
        cl_context made = __real_clCreateContext(all, count, devices, notify, data, error);
        if (made) return made;
    }
    return __real_clCreateContext(given, count, devices, notify, data, error);
}
