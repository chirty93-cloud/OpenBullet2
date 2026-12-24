// Immediate, per-user MSI action. The 0.1.0 uninstaller recursively clears INSTALLDIR.
#include <windows.h>
#include <msi.h>
#include <msiquery.h>
#include <filesystem>
#include <cstdlib>

extern "C" __declspec(dllexport) UINT __stdcall PreserveProfile(MSIHANDLE install) {
    namespace fs = std::filesystem;
    try {
        const auto local = _wgetenv(L"LOCALAPPDATA");
        if (!local || !fs::path(local).is_absolute()) return ERROR_INSTALL_FAILURE;
        const auto source = fs::path(local) / L"OpenBulletDesktop" / L"UserData";
        const auto target = fs::path(local) / L"OpenBulletDesktopData" / L"UserData";
        if (!fs::exists(source)) return ERROR_SUCCESS;
        // Never merge profiles, overwrite files or follow redirected directories.
        for (const auto& dir : {source.parent_path(), source, target.parent_path()}) {
            if (fs::exists(dir) && (!fs::is_directory(dir) ||
                    (GetFileAttributesW(dir.c_str()) & FILE_ATTRIBUTE_REPARSE_POINT))) {
                return ERROR_INSTALL_FAILURE;
            }
        }
        fs::create_directories(target.parent_path());
        if (MoveFileW(source.c_str(), target.c_str())) return ERROR_SUCCESS;
    } catch (...) {
        // Abort before RemoveExistingProducts, including on access errors.
    }
    auto message = MsiCreateRecord(0);
    MsiRecordSetStringW(message, 0, L"Cannot move UserData from OpenBulletDesktop to OpenBulletDesktopData. Close the app and check both profiles.");
    MsiProcessMessage(install, INSTALLMESSAGE_ERROR, message);
    MsiCloseHandle(message);
    return ERROR_INSTALL_FAILURE;
}
