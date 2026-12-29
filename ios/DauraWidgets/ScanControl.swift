import AppIntents
import SwiftUI
import WidgetKit

/// A button for the Lock Screen, Control Center or the Action button that opens the camera on a page of the Qur'an.
struct ScanQuranPageControl: ControlWidget {
    var body: some ControlWidgetConfiguration {
        StaticControlConfiguration(kind: "com.mujassir.daura.scan") {
            ControlWidgetButton(action: ScanQuranPageIntent()) {
                Label("Scan Qur'an Page", systemImage: "text.viewfinder")
            }
        }
        .displayName("Scan a Qur'an Page")
        .description("Opens Daura's camera to find the ayah on a page of the Qur'an.")
    }
}
