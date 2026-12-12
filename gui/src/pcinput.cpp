// SPDX-License-Identifier: LicenseRef-AGPL-3.0-only-OpenSSL

#include "pcinput.h"
#include "settings.h"

#include <QCursor>
#include <QKeyEvent>
#include <QKeySequence>
#include <QMouseEvent>
#include <QTimer>
#include <QWheelEvent>
#include <QWindow>

#include <algorithm>
#include <cmath>
#include <cstring>

// Inputs that are not keyboard keys (Qt::Key values stay below 0x02000000).
static const int INPUT_MOUSE_LEFT = 0x7f000001;
static const int INPUT_MOUSE_RIGHT = 0x7f000002;
static const int INPUT_MOUSE_MIDDLE = 0x7f000003;
static const int INPUT_MOUSE_BACK = 0x7f000004;
static const int INPUT_MOUSE_FORWARD = 0x7f000005;
static const int INPUT_WHEEL_UP = 0x7f000010;
static const int INPUT_WHEEL_DOWN = 0x7f000011;

// Targets: digital PS buttons use their ChiakiControllerButton bit (> 0); analog parts are negative.
enum PcTarget
{
	T_L2 = -1, T_R2 = -2,
	T_LS_UP = -10, T_LS_DOWN = -11, T_LS_LEFT = -12, T_LS_RIGHT = -13,
	T_RS_UP = -20, T_RS_DOWN = -21, T_RS_LEFT = -22, T_RS_RIGHT = -23,
};

static const int MOUSE_TICK_MS = 8;
static const int WHEEL_PULSE_MS = 80;
static const double FULL_STICK_PX_PER_MS = 1.2;   // mouse speed (at sens 1.0) that turns the stick fully

PcControlsConfig PcControlsConfig::Load(Settings *settings)
{
	PcControlsConfig c;
	if(!settings)
		return c;
	c.enabled = settings->GetPcControlsValue("enabled", false).toBool();
	c.binds = settings->GetPcControlsValue("binds", QString()).toString();
	c.drive_binds = settings->GetPcControlsValue("drive_binds", QString()).toString();
	c.drive_toggle = settings->GetPcControlsValue("drive_toggle", QString()).toString();
	c.drive_auto = settings->GetPcControlsValue("drive_auto", QString()).toString();
	c.aim_binds = settings->GetPcControlsValue("aim_binds", QString()).toString();
	c.aim_key = settings->GetPcControlsValue("aim_key", QString()).toString();
	c.mouse_sens = std::clamp(settings->GetPcControlsValue("mouse_sens", 1.0).toDouble(), 0.1, 10.0);
	c.mouse_deadzone = std::clamp(settings->GetPcControlsValue("mouse_deadzone", 0.2).toDouble(), 0.0, 0.6);
	c.invert_y = settings->GetPcControlsValue("invert_y", false).toBool();
	return c;
}

int PcInput::InputCode(const QString &raw)
{
	const QString name = raw.trimmed();
	const QString n = name.toLower();
	if(n.isEmpty())
		return 0;
	if(n == "mouseleft") return INPUT_MOUSE_LEFT;
	if(n == "mouseright") return INPUT_MOUSE_RIGHT;
	if(n == "mousemiddle") return INPUT_MOUSE_MIDDLE;
	if(n == "mouseback") return INPUT_MOUSE_BACK;
	if(n == "mouseforward") return INPUT_MOUSE_FORWARD;
	if(n == "wheelup") return INPUT_WHEEL_UP;
	if(n == "wheeldown") return INPUT_WHEEL_DOWN;
	if(n == "shift") return Qt::Key_Shift;
#ifdef Q_OS_MACOS
	// Qt on macOS reports the Command key as Key_Control and the physical Control key as Key_Meta.
	if(n == "ctrl") return Qt::Key_Meta;
	if(n == "cmd") return Qt::Key_Control;
#else
	if(n == "ctrl") return Qt::Key_Control;
#endif
	if(n == "alt") return Qt::Key_Alt;
	if(n == "tab") return Qt::Key_Tab;
	if(n == "capslock") return Qt::Key_CapsLock;
	if(n == "space") return Qt::Key_Space;
	if(n == "enter" || n == "return") return Qt::Key_Return;
	if(n == "esc" || n == "escape") return Qt::Key_Escape;
	QKeySequence seq = QKeySequence::fromString(name, QKeySequence::PortableText);
	if(seq.isEmpty())
		return 0;
	return seq[0].key();
}

int PcInput::TargetCode(const QString &raw)
{
	static const QHash<QString, int> targets = {
		{"cross", CHIAKI_CONTROLLER_BUTTON_CROSS}, {"moon", CHIAKI_CONTROLLER_BUTTON_MOON},
		{"circle", CHIAKI_CONTROLLER_BUTTON_MOON}, {"box", CHIAKI_CONTROLLER_BUTTON_BOX},
		{"square", CHIAKI_CONTROLLER_BUTTON_BOX}, {"pyramid", CHIAKI_CONTROLLER_BUTTON_PYRAMID},
		{"triangle", CHIAKI_CONTROLLER_BUTTON_PYRAMID},
		{"dpad_left", CHIAKI_CONTROLLER_BUTTON_DPAD_LEFT}, {"dpad_right", CHIAKI_CONTROLLER_BUTTON_DPAD_RIGHT},
		{"dpad_up", CHIAKI_CONTROLLER_BUTTON_DPAD_UP}, {"dpad_down", CHIAKI_CONTROLLER_BUTTON_DPAD_DOWN},
		{"l1", CHIAKI_CONTROLLER_BUTTON_L1}, {"r1", CHIAKI_CONTROLLER_BUTTON_R1},
		{"l3", CHIAKI_CONTROLLER_BUTTON_L3}, {"r3", CHIAKI_CONTROLLER_BUTTON_R3},
		{"options", CHIAKI_CONTROLLER_BUTTON_OPTIONS}, {"share", CHIAKI_CONTROLLER_BUTTON_SHARE},
		{"create", CHIAKI_CONTROLLER_BUTTON_SHARE}, {"touchpad", CHIAKI_CONTROLLER_BUTTON_TOUCHPAD},
		{"ps", CHIAKI_CONTROLLER_BUTTON_PS},
		{"l2", T_L2}, {"r2", T_R2},
		{"ls_up", T_LS_UP}, {"ls_down", T_LS_DOWN}, {"ls_left", T_LS_LEFT}, {"ls_right", T_LS_RIGHT},
		{"rs_up", T_RS_UP}, {"rs_down", T_RS_DOWN}, {"rs_left", T_RS_LEFT}, {"rs_right", T_RS_RIGHT},
	};
	return targets.value(raw.trimmed().toLower(), 0);
}

// Letter / digit / punctuation keys by position: with a Thai (or other) layout Qt reports the typed character,
// which would never match "W". Windows virtual-key codes and macOS key codes do not depend on the layout.
int PcInput::NormalizeKey(int qt_key, quint32 vk)
{
	if(qt_key >= 0x01000000 || qt_key == 0)   // Qt special keys (Shift, arrows, F1, ...) are layout-free
		return qt_key;
#if defined(Q_OS_WIN)
	if(vk >= 0x41 && vk <= 0x5A) return Qt::Key_A + int(vk - 0x41);
	if(vk >= 0x30 && vk <= 0x39) return Qt::Key_0 + int(vk - 0x30);
	switch(vk)
	{
		case 0xBA: return Qt::Key_Semicolon;
		case 0xBB: return Qt::Key_Equal;
		case 0xBC: return Qt::Key_Comma;
		case 0xBD: return Qt::Key_Minus;
		case 0xBE: return Qt::Key_Period;
		case 0xBF: return Qt::Key_Slash;
		case 0xC0: return Qt::Key_QuoteLeft;
		case 0xDB: return Qt::Key_BracketLeft;
		case 0xDC: return Qt::Key_Backslash;
		case 0xDD: return Qt::Key_BracketRight;
		case 0xDE: return Qt::Key_Apostrophe;
		case 0x20: return Qt::Key_Space;
	}
#elif defined(Q_OS_MACOS)
	static const QHash<quint32, int> mac = {
		{0x00, Qt::Key_A}, {0x0B, Qt::Key_B}, {0x08, Qt::Key_C}, {0x02, Qt::Key_D}, {0x0E, Qt::Key_E},
		{0x03, Qt::Key_F}, {0x05, Qt::Key_G}, {0x04, Qt::Key_H}, {0x22, Qt::Key_I}, {0x26, Qt::Key_J},
		{0x28, Qt::Key_K}, {0x25, Qt::Key_L}, {0x2E, Qt::Key_M}, {0x2D, Qt::Key_N}, {0x1F, Qt::Key_O},
		{0x23, Qt::Key_P}, {0x0C, Qt::Key_Q}, {0x0F, Qt::Key_R}, {0x01, Qt::Key_S}, {0x11, Qt::Key_T},
		{0x20, Qt::Key_U}, {0x09, Qt::Key_V}, {0x0D, Qt::Key_W}, {0x07, Qt::Key_X}, {0x10, Qt::Key_Y},
		{0x06, Qt::Key_Z},
		{0x1D, Qt::Key_0}, {0x12, Qt::Key_1}, {0x13, Qt::Key_2}, {0x14, Qt::Key_3}, {0x15, Qt::Key_4},
		{0x17, Qt::Key_5}, {0x16, Qt::Key_6}, {0x1A, Qt::Key_7}, {0x1C, Qt::Key_8}, {0x19, Qt::Key_9},
		{0x18, Qt::Key_Equal}, {0x1B, Qt::Key_Minus}, {0x1E, Qt::Key_BracketRight}, {0x21, Qt::Key_BracketLeft},
		{0x27, Qt::Key_Apostrophe}, {0x29, Qt::Key_Semicolon}, {0x2A, Qt::Key_Backslash}, {0x2B, Qt::Key_Comma},
		{0x2C, Qt::Key_Slash}, {0x2F, Qt::Key_Period}, {0x32, Qt::Key_QuoteLeft}, {0x31, Qt::Key_Space},
	};
	auto it = mac.find(vk);
	if(it != mac.end())
		return it.value();
#else
	Q_UNUSED(vk);
#endif
	if(qt_key >= 'a' && qt_key <= 'z')                 // Qt has no Key_a: lower-case letters are plain 'a'..'z'
		return qt_key - ('a' - Qt::Key_A);
	return qt_key;
}

QHash<int, QList<int>> PcInput::ParseBinds(const QString &text)
{
	QHash<int, QList<int>> out;
	for(const QString &part : text.split(';', Qt::SkipEmptyParts))
	{
		int eq = part.lastIndexOf('=');
		if(eq <= 0)
			continue;
		// "==r1" style: the key name itself may be '=' -> split on the last '='
		int input = InputCode(part.left(eq));
		int target = TargetCode(part.mid(eq + 1));
		if(!input || !target)
			continue;
		if(!out[input].contains(target))
			out[input].append(target);
	}
	return out;
}

PcInput::PcInput(const PcControlsConfig &config, QObject *parent)
	: QObject(parent)
{
	chiaki_controller_state_set_idle(&state);
	enabled = config.enabled;
	binds = ParseBinds(config.binds);
	drive_binds = ParseBinds(config.drive_binds);
	drive_toggle_name = config.drive_toggle.trimmed();
	drive_toggle = InputCode(drive_toggle_name);
	drive_auto_name = config.drive_auto.trimmed();
	drive_auto = drive_toggle ? InputCode(drive_auto_name) : 0;
	if(!drive_auto)
		drive_auto_name.clear();
	aim_binds = ParseBinds(config.aim_binds);
	aim_key = InputCode(config.aim_key);
	sens = config.mouse_sens;
	deadzone = config.mouse_deadzone;
	invert_y = config.invert_y;
	mouse_look = enabled;
	mouse_timer = new QTimer(this);
	mouse_timer->setTimerType(Qt::PreciseTimer);
	mouse_timer->setInterval(MOUSE_TICK_MS);
	connect(mouse_timer, &QTimer::timeout, this, &PcInput::MouseTick);
}

void PcInput::Press(int input)
{
	if(held.contains(input))
		return;
	held.insert(input);
	if(!driving && aim_key && input != aim_key && held.contains(aim_key) && aim_binds.contains(input))
		aim_held.insert(input);
	Recompute();
}

void PcInput::Release(int input)
{
	if(!held.remove(input))
		return;
	aim_held.remove(input);
	Recompute();
}

void PcInput::Recompute()
{
	uint32_t buttons = 0;
	bool l2 = false, r2 = false;
	bool lu = false, ld = false, ll = false, lr = false;
	bool ru = false, rd = false, rl = false, rr = false;
	for(int input : held)
	{
		const QList<int> *targets = nullptr;
		if(driving && drive_binds.contains(input))
			targets = &drive_binds[input];
		else if(aim_held.contains(input))
			targets = &aim_binds[input];
		else if(binds.contains(input))
			targets = &binds[input];
		if(!targets)
			continue;
		for(int t : *targets)
		{
			switch(t)
			{
				case T_L2: l2 = true; break;
				case T_R2: r2 = true; break;
				case T_LS_UP: lu = true; break;
				case T_LS_DOWN: ld = true; break;
				case T_LS_LEFT: ll = true; break;
				case T_LS_RIGHT: lr = true; break;
				case T_RS_UP: ru = true; break;
				case T_RS_DOWN: rd = true; break;
				case T_RS_LEFT: rl = true; break;
				case T_RS_RIGHT: rr = true; break;
				default:
					if(t > 0)
						buttons |= uint32_t(t);
					break;
			}
		}
	}
	auto axis = [](bool neg, bool pos) { return (pos ? 1.0 : 0.0) - (neg ? 1.0 : 0.0); };
	auto stick = [&](double x, double y, int16_t *ox, int16_t *oy) {
		double len = std::sqrt(x * x + y * y);
		if(len > 1.0) { x /= len; y /= len; }   // diagonals: same speed as straight, like a real stick
		*ox = int16_t(std::lround(x * 0x7fff));
		*oy = int16_t(std::lround(y * 0x7fff));
	};
	ChiakiControllerState s;
	chiaki_controller_state_set_idle(&s);
	s.buttons = buttons;
	s.l2_state = l2 ? 0xff : 0;
	s.r2_state = r2 ? 0xff : 0;
	stick(axis(ll, lr), axis(lu, ld), &s.left_x, &s.left_y);
	stick(axis(rl, rr), axis(ru, rd), &s.right_x, &s.right_y);
	// mouse look wins over the camera keys while the mouse moves
	if(mouse_rx || mouse_ry)
	{
		s.right_x = mouse_rx;
		s.right_y = mouse_ry;
	}
	if(memcmp(&s, &state, sizeof(s)) != 0)
	{
		state = s;
		emit StateChanged();
	}
}

bool PcInput::KeyEvent(QKeyEvent *event)
{
	if(!enabled)
		return false;
	if(paused)
		return true;
	const bool press = event->type() == QEvent::KeyPress;
	const int key = NormalizeKey(event->key(), event->nativeVirtualKey());
	if(event->isAutoRepeat())
		return true;
	if(drive_toggle && key == drive_toggle)
	{
		if(press)
		{
			driving = !driving;
			Recompute();
			emit DrivingChanged(driving);
		}
		return true;
	}
	if(press)
	{
		Press(key);
		if(drive_auto && key == drive_auto)
		{
			// get in / out of a vehicle: the key's own bind (Triangle) is already held, now swap the binds
			driving = !driving;
			Recompute();
			emit DrivingChanged(driving);
		}
	}
	else
		Release(key);
	return true;
}

static int MouseInput(Qt::MouseButton b)
{
	switch(b)
	{
		case Qt::LeftButton: return INPUT_MOUSE_LEFT;
		case Qt::RightButton: return INPUT_MOUSE_RIGHT;
		case Qt::MiddleButton: return INPUT_MOUSE_MIDDLE;
		case Qt::BackButton: return INPUT_MOUSE_BACK;
		case Qt::ForwardButton: return INPUT_MOUSE_FORWARD;
		default: return 0;
	}
}

bool PcInput::MouseButtonEvent(QMouseEvent *event, bool press)
{
	if(!enabled)
		return false;
	if(paused)
		return true;
	int input = MouseInput(event->button());
	if(input)
	{
		if(press)
			Press(input);
		else
			Release(input);
	}
	return true;
}

bool PcInput::MouseMoveEvent(QMouseEvent *event, QWindow *window)
{
	if(!enabled)
		return false;
	if(paused || !mouse_look || !window || !window->isActive())
		return true;
	const QPointF center(window->width() / 2.0, window->height() / 2.0);
	const QPointF d = event->position() - center;
	if(std::abs(d.x()) < 0.5 && std::abs(d.y()) < 0.5)
		return true;                                   // our own re-centre
	acc_x += d.x();
	acc_y += d.y();
	if(window->cursor().shape() != Qt::BlankCursor)
		window->setCursor(Qt::BlankCursor);
	QCursor::setPos(window->mapToGlobal(center.toPoint()));
	if(!mouse_timer->isActive())
		mouse_timer->start();
	return true;
}

void PcInput::MouseTick()
{
	const double vx = acc_x / MOUSE_TICK_MS, vy = acc_y / MOUSE_TICK_MS;
	const bool moved = acc_x != 0 || acc_y != 0;
	acc_x = acc_y = 0;
	// light smoothing: the OS delivers mouse moves in bursts that do not line up with our ticks
	vel_x = 0.5 * vel_x + 0.5 * vx;
	vel_y = 0.5 * vel_y + 0.5 * vy;
	idle_ticks = moved ? 0 : idle_ticks + 1;
	if(idle_ticks >= 3)
		vel_x = vel_y = 0;

	int16_t rx = 0, ry = 0;
	double speed = std::sqrt(vel_x * vel_x + vel_y * vel_y);
	if(speed > 0.01)
	{
		double mag = std::min(1.0, speed * sens / FULL_STICK_PX_PER_MS);
		double out = deadzone + (1.0 - deadzone) * mag;    // start just past the game's dead zone
		double x = vel_x / speed * out, y = vel_y / speed * out * (invert_y ? -1.0 : 1.0);
		rx = int16_t(std::lround(std::clamp(x, -1.0, 1.0) * 0x7fff));
		ry = int16_t(std::lround(std::clamp(y, -1.0, 1.0) * 0x7fff));
	}
	if(rx != mouse_rx || ry != mouse_ry)
	{
		mouse_rx = rx;
		mouse_ry = ry;
		Recompute();
	}
	if(idle_ticks > 50)
		mouse_timer->stop();
}

bool PcInput::WheelEvent(QWheelEvent *event)
{
	if(!enabled)
		return false;
	if(paused)
		return true;
	const int dy = event->angleDelta().y();
	if(!dy)
		return true;
	const int input = dy > 0 ? INPUT_WHEEL_UP : INPUT_WHEEL_DOWN;
	if(held.contains(input))
		return true;                     // one notch at a time: each press needs a release in between
	Press(input);
	QTimer::singleShot(WHEEL_PULSE_MS, this, [this, input]() { Release(input); });
	return true;
}

void PcInput::ReleaseAll()
{
	held.clear();
	aim_held.clear();
	acc_x = acc_y = vel_x = vel_y = 0;
	mouse_rx = mouse_ry = 0;
	if(mouse_timer)
		mouse_timer->stop();
	Recompute();
}

void PcInput::SetPaused(bool p)
{
	if(paused == p)
		return;
	paused = p;
	ReleaseAll();
}
