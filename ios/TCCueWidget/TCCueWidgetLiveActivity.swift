import ActivityKit
import AppIntents
import WidgetKit
import SwiftUI

struct TCCueWidgetLiveActivity: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: TCCueActivityAttributes.self) { context in
            LockScreenView(state: context.state, isStale: context.isStale)
        } dynamicIsland: { context in
            DynamicIsland {
                DynamicIslandExpandedRegion(.leading) {
                    HStack(spacing: 5) {
                        Circle()
                            .fill(hexColor(context.state.currentCueColor))
                            .frame(width: 8, height: 8)
                        StatusText(state: context.state, isStale: context.isStale, idle: "TC")
                            .font(.system(size: 10, weight: .bold, design: .rounded))
                            .foregroundStyle(context.isStale ? .orange : .white.opacity(0.72))
                    }
                    .padding(.leading, 6) // sonst schneidet die Rundung an
                }
                DynamicIslandExpandedRegion(.trailing) {
                    LiveTimecodeText(state: context.state, isStale: context.isStale, size: 12, mode: .full)
                        .foregroundStyle(.white.opacity(context.isStale ? 0.45 : 0.82))
                        .padding(.trailing, 6)
                }
                DynamicIslandExpandedRegion(.bottom) {
                    VStack(alignment: .leading, spacing: 6) {
                        HStack(spacing: 8) {
                            Text(context.state.currentCueTitle)
                                .font(.system(size: 16, weight: .semibold, design: .rounded))
                                .foregroundStyle(.white)
                                .lineLimit(1)
                                .minimumScaleFactor(0.82)
                                .frame(maxWidth: .infinity, alignment: .leading)
                            StopButton()
                        }

                        if let task = context.state.task {
                            TaskRow(task: task)
                        } else if let next = context.state.nextCueTitle,
                                  let nextTc = context.state.nextCueTc {
                            HStack(spacing: 6) {
                                Text("DANACH")
                                    .font(.system(size: 9, weight: .bold, design: .rounded))
                                    .tracking(0.8)
                                    .foregroundStyle(hexColor(context.state.currentCueColor))
                                Text(next)
                                    .font(.system(size: 11, weight: .medium, design: .rounded))
                                    .foregroundStyle(.white.opacity(0.7))
                                    .lineLimit(1)
                                Spacer(minLength: 4)
                                Text(shortTc(nextTc))
                                    .font(.system(size: 10, weight: .medium, design: .monospaced))
                                    .foregroundStyle(.white.opacity(0.48))
                            }
                            .frame(height: 16)
                        }
                    }
                    .padding(.top, 2)
                    .padding(.bottom, 8)
                }
            } compactLeading: {
                Circle()
                    .fill(context.isStale ? .orange : hexColor(context.state.currentCueColor))
                    .frame(width: 9, height: 9)
            } compactTrailing: {
                LiveTimecodeText(state: context.state, isStale: context.isStale, size: 11, mode: .compact)
                    .foregroundStyle(context.isStale ? .orange : .white)
                    // Keine Mindestbreite: Auf schmalen Inseln würde sonst abgeschnitten
                    .frame(maxWidth: 48)
            } minimal: {
                Circle()
                    .fill(context.isStale ? .orange : hexColor(context.state.currentCueColor))
                    .frame(width: 11, height: 11)
            }
            .widgetURL(openURL(context.state))
            .keylineTint(hexColor(context.state.currentCueColor))
        }
    }
}

// MARK: - Lock Screen View

private struct LockScreenView: View {
    let state: TCCueActivityAttributes.ContentState
    let isStale: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: 9) {
            HStack(spacing: 6) {
                Capsule()
                    .fill(hexColor(state.currentCueColor))
                    .frame(width: 20, height: 5)
                StatusText(state: state, isStale: isStale, idle: "TIMECODE")
                    .font(.system(size: 9, weight: .bold, design: .rounded))
                    .tracking(0.8)
                    .foregroundStyle(isStale ? .orange : hexColor(state.currentCueColor))
                Spacer(minLength: 8)
                LiveTimecodeText(state: state, isStale: isStale, size: 13, mode: .full)
                    .foregroundStyle(.white.opacity(isStale ? 0.45 : 0.82))
                StopButton()
            }

            HStack(alignment: .firstTextBaseline, spacing: 8) {
                Text(state.currentCueTitle)
                    .font(.system(size: 18, weight: .semibold, design: .rounded))
                    .foregroundStyle(.white)
                    .lineLimit(state.task == nil ? 2 : 1)
                Spacer(minLength: 6)
                if let cueTc = state.currentCueTc {
                    Text(shortTc(cueTc))
                        .font(.system(size: 11, weight: .semibold, design: .monospaced))
                        .foregroundStyle(hexColor(state.currentCueColor))
                }
            }

            if let next = state.nextCueTitle, let nextTc = state.nextCueTc {
                HStack(spacing: 7) {
                    Text("DANACH")
                        .font(.system(size: 9, weight: .bold, design: .rounded))
                        .tracking(0.8)
                        .foregroundStyle(hexColor(state.currentCueColor))
                    Text(next)
                        .font(.system(size: 11, weight: .medium, design: .rounded))
                        .foregroundStyle(.white.opacity(0.72))
                        .lineLimit(1)
                    Spacer(minLength: 4)
                    Text(shortTc(nextTc))
                        .font(.system(size: 10, weight: .medium, design: .monospaced))
                        .foregroundStyle(.white.opacity(0.48))
                }
            } else {
                Text("Kein weiterer Cue")
                    .font(.system(size: 11))
                    .foregroundStyle(.white.opacity(0.4))
            }

            if let task = state.task {
                TaskRow(task: task)
            }
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 13)
        .widgetURL(openURL(state))
        .activityBackgroundTint(Color(red: 0.035, green: 0.035, blue: 0.05))
        .activitySystemActionForegroundColor(.white)
    }
}

// MARK: - Mithören beenden

private struct StopButton: View {
    var body: some View {
        Button(intent: StopListeningIntent()) {
            Text("Beenden")
                .font(.system(size: 11, weight: .semibold, design: .rounded))
                .foregroundStyle(.white.opacity(0.9))
                .padding(.horizontal, 10)
                .frame(height: 24)
                .background(.white.opacity(0.16), in: Capsule())
        }
        .buttonStyle(.plain)
        .fixedSize()
        .accessibilityLabel("Mithören beenden")
    }
}

// MARK: - Aufgabe abhaken

private struct TaskRow: View {
    let task: TCCueActivityAttributes.PendingTask

    var body: some View {
        Button(intent: CompleteTaskIntent(task: task)) {
            HStack(spacing: 9) {
                Image(systemName: task.failed ? "exclamationmark.circle" : "circle")
                    .font(.system(size: 17, weight: .medium))
                    .foregroundStyle(task.failed ? .orange : .teal)
                Text(task.itemText)
                    .font(.system(size: 12, weight: .medium, design: .rounded))
                    .foregroundStyle(.white.opacity(0.9))
                    .lineLimit(1)
                    .minimumScaleFactor(0.85)
                Spacer(minLength: 4)
                Text(task.failed ? "Nicht gespeichert" : task.openCount == 1 ? "letzter Punkt" : "\(task.openCount) offen")
                    .font(.system(size: 9, weight: .semibold, design: .rounded))
                    .foregroundStyle(task.failed ? .orange : .teal)
                    .layoutPriority(1)
            }
            .padding(.horizontal, 10)
            .frame(maxWidth: .infinity, minHeight: 34)
            .background(.teal.opacity(0.16), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
        }
        .buttonStyle(.plain)
        .accessibilityLabel("\(task.itemText) abhaken")
        .accessibilityHint(task.checklistTitle)
    }
}

// MARK: - Helpers

/// Tipp auf das Banner: zur fälligen Aufgabenliste, sonst zum aktuellen Cue.
private func openURL(_ state: TCCueActivityAttributes.ContentState) -> URL? {
    let base = URL(string: "qlyst://live")
    guard let task = state.task else { return base }
    return base?.appending(path: task.checklistId)
}

/// Nennt immer die Uhrzeit des letzten Updates. So ist auch dann erkennbar, dass die
/// Anzeige alt ist, wenn iOS sie noch nicht als veraltet neu gezeichnet hat.
private struct StatusText: View {
    let state: TCCueActivityAttributes.ContentState
    let isStale: Bool
    let idle: String

    var body: some View {
        // Veraltet heißt: iOS hat die App angehalten oder abgeschossen
        Text("\(isStale ? "ANGEHALTEN" : state.isTcRunning ? "LIVE" : idle) · \(state.receivedAt, format: .dateTime.hour().minute())")
            .lineLimit(1)
            .minimumScaleFactor(0.7)
    }
}

private struct LiveTimecodeText: View {
    enum Mode {
        case full
        case compact
    }

    let state: TCCueActivityAttributes.ContentState
    let isStale: Bool
    let size: CGFloat
    let mode: Mode

    private var runsUntil: Date {
        state.receivedAt.addingTimeInterval(TCCueActivityAttributes.staleAfter)
    }

    var body: some View {
        Group {
            // Der Zähler hat ein festes Ende und bleibt dort von selbst stehen: iOS meldet
            // `isStale` oft erst Minuten später, der echte Timecode kann dann längst
            // stehen oder in einen anderen Song gesprungen sein.
            if !isStale, state.isTcRunning, let anchor = state.tcAnchorDate, anchor < runsUntil {
                Text(timerInterval: anchor...runsUntil, countsDown: false)
            } else {
                Text(mode == .compact ? shortTc(state.currentTc) : state.currentTc)
            }
        }
        .font(.system(size: size, weight: .semibold, design: .monospaced))
        .monospacedDigit()
        .lineLimit(1)
        .minimumScaleFactor(0.72)
        // Der mitlaufende Zähler beansprucht die ganze Breite und steht sonst links.
        .multilineTextAlignment(.trailing)
        .frame(maxWidth: .infinity, alignment: .trailing)
    }
}

private func shortTc(_ tc: String) -> String {
    let parts = tc.split(separator: ":")
    guard parts.count == 4 else { return tc }
    return "\(parts[1]):\(parts[2])"
}

private func hexColor(_ hex: String) -> Color {
    var h = hex.trimmingCharacters(in: .whitespacesAndNewlines)
    if h.hasPrefix("#") { h = String(h.dropFirst()) }
    guard h.count == 6, let val = UInt64(h, radix: 16) else { return .accentColor }
    return Color(
        red:   Double((val >> 16) & 0xFF) / 255,
        green: Double((val >>  8) & 0xFF) / 255,
        blue:  Double( val        & 0xFF) / 255
    )
}
