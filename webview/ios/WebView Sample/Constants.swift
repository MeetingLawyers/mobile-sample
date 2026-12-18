import Foundation

/// Demo values, read from the repo-root `.env` through `Config.xcconfig` and `Info.plist`.
enum Constants {
    /// `ML_WEB_URL` is written without `https://` because `//` starts a comment in `.xcconfig`.
    static let webURL: URL? = {
        let value = Bundle.main.object(forInfoDictionaryKey: "MLWebURL") as? String ?? ""
        return value.isEmpty ? nil : URL(string: "https://\(value)")
    }()
}
