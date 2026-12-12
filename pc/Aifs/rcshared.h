#ifndef RCSHARED_H
#define RCSHARED_H

#include <QJsonArray>
#include <QJsonDocument>
#include <QJsonObject>
#include <QObject>
#include <QString>
#include <functional>

// Remote control: small pieces used by both sides —
//   RcHostService (this PC is controlled; works without login) and RcBackend (this PC controls another; needs login).

// Four quality tiers. A tier is the resolution that gets transmitted (confirmed with the user on 12-12):
// smooth 720p / standard 1080p / HD 2K / original 4K, each with a frame rate and a bitrate cap.
//   - Host screen larger than the tier: scaled down to the tier (an 8K screen sends 4K on "original").
//   - Host screen smaller than the tier: scaled UP to the tier, keeping the aspect ratio (an 800x600 screen sends
//     960x720 / 1440x1080 / 1920x1440 / 2880x2160). The user asked for this explicitly on 12-12; it costs the host
//     more GPU / CPU and more bandwidth than sending the screen as it is.
// The bitrate is a cap, not a constant: a still picture uses far less, motion pushes it towards the cap.
// The cap actually used follows the size that is sent (rcFitBitrate: at most 0.1 bit per pixel per frame).
// A host running an older build does not know tier 3 ("original", added 12-11) and reports its current tier back.
struct RcTier { int maxW, maxH, fps, kbps; };
inline constexpr RcTier kRcTiers[] = {
    { 1280, 720, 20, 1500 },     // 0 smooth
    { 1920, 1080, 30, 4000 },    // 1 standard
    { 2560, 1440, 60, 10000 },   // 2 HD
    { 3840, 2160, 60, 20000 },   // 3 original
};
inline constexpr int kRcTierCount = int(sizeof(kRcTiers) / sizeof(kRcTiers[0]));

inline QString rcJsonLine(const QJsonObject &o)
{
    return QString::fromUtf8(QJsonDocument(o).toJson(QJsonDocument::Compact));
}

/**
 * webrtcbin takes a single STUN server. The backend's list starts with our own node, which may be down,
 * so each one is tried with a STUN Binding request (700 ms each) and the first that answers is used.
 * The answer is remembered for 10 minutes.
 */
class RcStunPicker : public QObject
{
    Q_OBJECT
public:
    explicit RcStunPicker(QObject *parent = nullptr) : QObject(parent) {}
    /** done gets "host:port", or an empty string when none answered (LAN-only candidates then). */
    void pick(const QJsonArray &iceServers, std::function<void(QString)> done);

private:
    QString m_cache;
    qint64 m_cacheAtMs = 0;
};

#endif // RCSHARED_H
