//  ClubOverviewTab.swift
//  The club page's Overview: About, then a lane per member — the book's
//  chapter bar filled to where they are, their chapter and when they last read
//  under it — then Invite a reader and the invitations still waiting. The
//  preview an invitee or a passer-by sees shares About and the member rows.

import SwiftUI

struct ClubOverviewTab: View {
    let model: ClubDetailModel
    let club: Club
    let viewerId: Int64?
    var onInvite: () -> Void
    var onRemove: (ClubMember) -> Void

    @Environment(\.palette) private var palette

    var body: some View {
        VStack(alignment: .leading, spacing: 30) {
            ClubAbout(club: club)

            VStack(alignment: .leading, spacing: 0) {
                CountedHeading(title: "Members", count: club.members.count)
                ForEach(model.lanes(viewerId: viewerId)) { lane in
                    laneRow(lane)
                    Hairline()
                }
                if model.isMember || model.canRun {
                    DashedAddRow(title: "Invite a reader", identifier: "club-invite-open", action: onInvite)
                }
            }

            if !club.invitations.isEmpty {
                VStack(alignment: .leading, spacing: 0) {
                    CountedHeading(title: "Invited", count: nil)
                    ForEach(club.invitations) { invitation in
                        invitedRow(invitation)
                        Hairline()
                    }
                }
            }
        }
    }

    /// Only the owner (or an admin) gets anything from tapping someone else's lane.
    @ViewBuilder
    private func laneRow(_ lane: ClubLane) -> some View {
        if model.canRun, !lane.isYou, !lane.member.isOwner {
            Menu {
                Button(role: .destructive) { onRemove(lane.member) } label: {
                    Label("Remove from club", systemImage: "person.badge.minus")
                }
            } label: {
                MemberLaneRow(lane: lane, chapterStarts: model.chapterStarts)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("club-lane-\(lane.id)")
        } else {
            MemberLaneRow(lane: lane, chapterStarts: model.chapterStarts)
                .accessibilityIdentifier("club-lane-\(lane.id)")
        }
    }

    private func invitedRow(_ invitation: ClubPendingInvitation) -> some View {
        HStack(spacing: 12) {
            UserAvatar(
                id: invitation.person.userId, name: invitation.person.name,
                hasAvatar: invitation.person.hasAvatar, size: 36
            )
            VStack(alignment: .leading, spacing: 2) {
                Text(invitation.person.name)
                    .font(.ui(15.5, weight: .semibold))
                    .foregroundStyle(palette.ink0Color)
                Text("Invited \(ClubsFlow.day(invitation.invitedAt))")
                    .font(.ui(13.5))
                    .foregroundStyle(palette.ink2Color)
            }
            Spacer(minLength: 0)
            if model.canCancel(invitation, viewerId: viewerId) {
                Button("Cancel") {
                    Task { await model.cancelInvitation(invitation.person.userId) }
                }
                .buttonStyle(QuietPillStyle(height: 34))
                .disabled(model.isBusy)
                .accessibilityIdentifier("club-invitation-cancel-\(invitation.id)")
            }
        }
        .padding(.vertical, 12)
    }
}

/// About: what the club says of itself, when it began, how many books it has read, and who may join.
struct ClubAbout: View {
    let club: Club

    @Environment(\.palette) private var palette

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text("About")
                .font(.display(26))
                .foregroundStyle(palette.ink0Color)
                .accessibilityAddTraits(.isHeader)
            if let description = club.summary.description.nilIfBlank {
                Text(description)
                    .font(.ui(15))
                    .foregroundStyle(palette.ink1Color)
                    .padding(.top, 4)
            }
            VStack(spacing: 0) {
                row("Started", ClubsFlow.monthYear(club.summary.createdAt))
                if club.summary.booksRead > 0 {
                    row("Books read", "\(club.summary.booksRead)")
                }
                row("Open to", ClubsFlow.openTo(club.summary.visibility))
            }
            .padding(.top, 10)
        }
        .padding(18)
        .background(
            RoundedRectangle(cornerRadius: Radius.lg, style: .continuous).fill(palette.bg1Color)
        )
        .overlay(
            RoundedRectangle(cornerRadius: Radius.lg, style: .continuous)
                .strokeBorder(palette.line2.color, lineWidth: 0.5)
        )
    }

    /// A hairline, then the label and its value: the record's rule, in the comps' sentence case.
    private func row(_ label: String, _ value: String) -> some View {
        VStack(spacing: 0) {
            Hairline()
            HStack(spacing: Spacing.md) {
                Text(label)
                    .font(.ui(15))
                    .foregroundStyle(palette.ink2Color)
                Spacer(minLength: Spacing.sm)
                Text(value)
                    .font(.ui(15, weight: .semibold))
                    .foregroundStyle(palette.ink0Color)
            }
            .padding(.vertical, 12)
            .accessibilityElement(children: .combine)
        }
    }
}

/// `Members 5`: a section heading in the display face with a quiet count beside it.
struct CountedHeading<Trailing: View>: View {
    let title: String
    let count: Int?
    @ViewBuilder var trailing: () -> Trailing

    @Environment(\.palette) private var palette

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: 8) {
            Text(title)
                .font(.display(28))
                .foregroundStyle(palette.ink0Color)
            if let count {
                Text("\(count)")
                    .font(.ui(17))
                    .foregroundStyle(palette.ink3Color)
            }
            Spacer(minLength: 0)
            trailing()
        }
        .padding(.bottom, 10)
        .overlay(alignment: .bottom) { Hairline() }
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isHeader)
    }
}

extension CountedHeading where Trailing == EmptyView {
    init(title: String, count: Int?) {
        self.init(title: title, count: count, trailing: { EmptyView() })
    }
}

/// `All 14 ›`, the link beside a heading into the full list.
struct AllLink: View {
    let count: Int
    let action: () -> Void

    @Environment(\.palette) private var palette

    var body: some View {
        Button(action: action) {
            HStack(spacing: 4) {
                Text("All \(count)")
                Image(systemName: "chevron.right").font(.system(size: 12, weight: .semibold))
            }
            .font(.ui(15, weight: .semibold))
            .foregroundStyle(palette.ink1Color)
            .frame(minHeight: 44)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

/// A row that adds something: a dashed ring with a plus, and what it does.
struct DashedAddRow: View {
    let title: String
    var identifier: String?
    let action: () -> Void

    @Environment(\.palette) private var palette

    var body: some View {
        Button {
            Haptics.tap()
            action()
        } label: {
            HStack(spacing: 14) {
                Circle()
                    .strokeBorder(palette.ink2Color, style: StrokeStyle(lineWidth: 1, dash: [3, 3]))
                    .frame(width: 36, height: 36)
                    .overlay {
                        Image(systemName: "plus").font(.system(size: 15, weight: .medium))
                    }
                Text(title).font(.ui(15.5, weight: .semibold))
                Spacer(minLength: 0)
            }
            .foregroundStyle(palette.ink0Color)
            .padding(.vertical, 12)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier(identifier ?? "")
    }
}

/// One member: avatar, name with Owner beside it, their state, the bar, and the line under it.
struct MemberLaneRow: View {
    let lane: ClubLane
    let chapterStarts: [Double]

    @Environment(\.palette) private var palette

    var body: some View {
        HStack(alignment: .top, spacing: 12) {
            UserAvatar(
                id: lane.member.id, name: lane.member.person.name,
                hasAvatar: lane.member.person.hasAvatar, size: 36
            )
            VStack(alignment: .leading, spacing: 7) {
                HStack(alignment: .firstTextBaseline, spacing: 7) {
                    Text(lane.name)
                        .font(.ui(15.5, weight: .semibold))
                        .foregroundStyle(palette.ink0Color)
                        .lineLimit(1)
                    if lane.member.isOwner {
                        Text("Owner")
                            .font(.ui(13.5))
                            .foregroundStyle(palette.ink2Color)
                    }
                    Spacer(minLength: 0)
                    if let state = lane.stateLabel {
                        Text(state)
                            .font(.ui(15))
                            .foregroundStyle(lane.progress?.state == .notTracked ? palette.ink2Color : palette.ink0Color)
                    }
                }
                if lane.progress != nil {
                    ChapterBar(
                        starts: chapterStarts,
                        fraction: lane.fraction,
                        fill: lane.isYou ? palette.bookRibbon : palette.ink1Color.opacity(0.75),
                        height: 5
                    )
                    .accessibilityHidden(true)
                }
                if let detail = lane.detail(chapterStarts: chapterStarts) {
                    Text(detail)
                        .font(.ui(13.5))
                        .foregroundStyle(palette.ink2Color)
                }
            }
            .padding(.top, lane.progress == nil ? 8 : 0)
        }
        .padding(.vertical, 12)
        .accessibilityElement(children: .combine)
    }
}

/// A book's chapters as a row of divisions, filled to `fraction` — the stage
/// bar's divisions without its flag, at a lane's size.
struct ChapterBar: View {
    let starts: [Double]
    let fraction: Double
    let fill: Color
    var height: CGFloat = 5

    @Environment(\.palette) private var palette

    private static let gap: CGFloat = 3

    var body: some View {
        let segments = StageProgress.segments(weights: StageProgress.weights(starts: starts), fraction: fraction)
        GeometryReader { geometry in
            let room = max(0, geometry.size.width - Self.gap * CGFloat(max(0, segments.count - 1)))
            let total = segments.reduce(0) { $0 + $1.weight }
            HStack(spacing: Self.gap) {
                ForEach(Array(segments.enumerated()), id: \.offset) { _, segment in
                    GeometryReader { cell in
                        ZStack(alignment: .leading) {
                            palette.ink0Color.opacity(0.14)
                            fill.frame(width: cell.size.width * segment.fill)
                        }
                    }
                    .clipShape(Capsule())
                    .frame(width: total > 0 ? room * segment.weight / total : 0)
                }
            }
        }
        .frame(height: height)
    }
}

/// What an invitee or a reader passing an open club sees below the stage:
/// the consent line, About and the members, with the answer in the bar.
struct ClubPreview: View {
    let club: Club
    var onAllMembers: () -> Void

    @Environment(\.palette) private var palette

    static let shownMembers = 5

    var body: some View {
        VStack(alignment: .leading, spacing: 24) {
            Text(ClubsFlow.consentLine)
                .font(.ui(15))
                .foregroundStyle(palette.ink1Color)
            ClubAbout(club: club)
            VStack(alignment: .leading, spacing: 0) {
                CountedHeading(title: "Members", count: club.members.count) {
                    if club.members.count > Self.shownMembers {
                        AllLink(count: club.members.count, action: onAllMembers)
                    }
                }
                ForEach(club.members.prefix(Self.shownMembers)) { member in
                    MemberNameRow(member: member)
                    Hairline()
                }
            }
        }
    }
}

/// A member by name alone, with Owner at the end.
struct MemberNameRow: View {
    let member: ClubMember

    @Environment(\.palette) private var palette

    var body: some View {
        HStack(spacing: 12) {
            UserAvatar(id: member.id, name: member.person.name, hasAvatar: member.person.hasAvatar, size: 34)
            Text(member.person.name)
                .font(.ui(15.5, weight: .semibold))
                .foregroundStyle(palette.ink0Color)
            Spacer(minLength: 0)
            if member.isOwner {
                Text("Owner").font(.ui(14)).foregroundStyle(palette.ink2Color)
            }
        }
        .padding(.vertical, 11)
        .accessibilityElement(children: .combine)
    }
}

/// Where the Notes tab's body goes once shared notes reach the server.
///
/// A placeholder on purpose: the shared-note endpoints this tab reads arrive in
/// a later change, and this view is what that change replaces.
struct ClubNotesPlaceholder: View {
    var body: some View {
        EmptyStateView(
            icon: "quote.bubble",
            title: "No notes yet",
            message: "Notes members share with the club appear here."
        )
        .frame(minHeight: 320)
        .accessibilityIdentifier("club-notes-placeholder")
    }
}
