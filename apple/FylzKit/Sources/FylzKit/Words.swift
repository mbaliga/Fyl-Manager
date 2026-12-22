import Foundation

/// What to tell a person, in the same words as the desktop app.
public enum Words {
    public static func text(for error: CoreError) -> String {
        let name = (error.path as NSString).lastPathComponent
        let named = name.isEmpty ? "This file" : name
        switch error.code {
        case "not_found": return "\(named) is no longer there."
        case "exists": return "There is already something called \(name)."
        case "denied": return "Fylz isn\u{2019}t allowed to read or change \(name.isEmpty ? "this" : name)."
        case "no_space": return "There isn\u{2019}t enough free space."
        case "read_only": return "This place can only be read."
        case "invalid_name": return "This name can\u{2019}t be used: \(error.detail)."
        case "changed": return "\(named) changed on the way. Try again."
        case "unsupported":
            return error.detail.contains("ncrypt")
                ? "Fylz can\u{2019}t open this kind of password protection."
                : "Fylz can\u{2019}t open \(name.isEmpty ? "this" : name)."
        case "damaged": return "\(named) is damaged."
        case "needs_password": return "This needs a password."
        case "wrong_password": return "That password is not right."
        case "unsafe": return "This archive tries to write outside its folder, so nothing was unpacked."
        case "cancelled": return "Stopped."
        default: return error.detail.isEmpty ? "Something went wrong." : error.detail
        }
    }

    public static func count(_ n: Int, _ one: String, _ many: String) -> String {
        "\(n) \(n == 1 ? one : many)"
    }

    /// `report` for `report.pdf`, `photos` for a folder `photos`: the name to offer for an archive.
    public static func archiveName(for names: [String]) -> String {
        guard names.count == 1, let name = names.first else { return "Archive" }
        let stem = (name as NSString).deletingPathExtension
        return stem.isEmpty ? name : stem
    }
}
