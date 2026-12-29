/*
 * StickLab Licht-Motor (LICHT_PLAN.md, LD2 und LD7 vom 12.12.2026). Läuft als root (über PServerBinder gestartet,
 * mit der App geliefert als libsllight.so, Prüfsumme in LightMotor.kt). Zwei Aufgaben:
 *  1. LED-Farben der App an die beiden LED-Chips der Sticks schreiben, direkt über I2C (Test L0g bewiesen):
 *     Odin 3 / Odin 3 Portal: links /dev/i2c-11, rechts /dev/i2c-10, Adresse 0x3c, Namen htr3212l / htr3212r
 *     AYN Thor:               links /dev/i2c-3,  rechts /dev/i2c-6,  Adresse 0x3c, Namen htr3212l / htr3212r
 *     NUR die Helligkeitsregister 0x0D-0x18 (12 Kanäle = 4 LEDs x Rot/Grün/Blau) und das Übernahme-Register 0x25,
 *     dazu mit festen Werten (nie aus der App): SHUTDOWN 0x00 = 0x01 (Chip wach) und LED_CONTROL 0x32-0x3d = 0x01
 *     (Kanal an, voller Strom). Registerplan aus dem Linux-Treiber für den Odin 3 (Armbian/ROCKNIX leds-htr3212).
 *  1a. Chips wach halten (LICHT_PLAN.md 17, Entscheidung U1/U4/U5 vom 14.12.2026): Standby legt die Chips schlafen
 *     (Test L0i). Darum beim Start und danach jede Sekunde aufwecken, vollen Strom setzen und das letzte Bild neu
 *     schreiben, auf dem Odin 3 und dem Odin 3 Portal (gleiche Chips, Diagnose 1.4). Andere LED_CONTROL-Werte nie.
 *     Kachel "Joystick light" aus schaltet die Chips dagegen über ihre Einschalt-Pins ab (GPIO 87/88, 14.12.2026):
 *     dann bleibt es dunkel, so gewollt (Besitzer: Kachel = Hauptschalter). Nach "Kachel an" kommt das Bild in 1 s zurück.
 *  1b. Schreibfehler aushalten (U2): Im Standby scheitert jedes Schreiben. Dann alle ERROR_RETRY_MS neu versuchen und
 *     nach Erfolg aufwecken + ganzes Bild neu schreiben; erst nach ERROR_LIMIT_MS ohne Erfolg Ende.
 *  2. Tasten, Sticks und Trigger des Controllers NUR MITLESEN (kein Abgreifen, keine Verzögerung im Spiel) und an
 *     die App melden – für Tasten-Blitz, Richtungslicht und Trigger glow.
 *
 * Verbindung zur App: Unix-Socket im abstrakten Namensraum (Name als Argument, je App-Version eigener Name).
 * Nur die App mit der Benutzernummer aus dem Argument darf sich verbinden (SO_PEERCRED), damit keine fremde App
 * Tasten mitlesen oder die LEDs steuern kann. Genau eine Verbindung; endet sie, endet das Programm.
 *
 * Nachricht App -> Motor: 'F' + 24 Bytes (12 Kanäle links, 12 Kanäle rechts, je 0-255); 'Q' = sofort aufhören
 *                          (die App schickt es beim Ausschalten, damit die LEDs nicht erst nach dem Not-Aus ausgehen).
 * Nachricht Motor -> App: 8 Bytes: Art ('K' Taste, 'A' Achse), 0, Code (2 Bytes, little endian),
 *                          Wert (4 Bytes, little endian). Tasten 0/1, Sticks -1000..1000, Trigger 0..1000.
 *
 * Sicherheit: Namen beider Chips werden vor dem ersten Schreiben geprüft, sonst Ende ohne Schreiben.
 * Kein Befehl aus der App, nur Farbwerte. Not-Aus: kein Lebenszeichen der App für IDLE_LIMIT_MS -> Ende.
 * SHUTDOWN und LED_CONTROL nur mit den festen Werten CHIP_AWAKE und LED_CONTROL_FULL (nie mehr Strom als AYN nach
 * "Kachel an"). Kalibrierung, Firmware und Controller-Chip werden nie berührt, die LED-Chips nie gelesen (i2cget
 * hängte am 13.12.2026 die Leitung auf).
 * Beim Ende alle LEDs aus; das Startskript (LightMotor.kt) stellt danach die Farbe des Odin-Menüs wieder her.
 *
 * Bauen: NDK clang, siehe PROJEKT_DOKU.md Abschnitt 8 ("Licht-Motor bauen").
 * Aufruf: libsllight.so run <socketname> <uid>   (ohne Argumente: nur Hinweis, Code 2, öffnet nichts)
 */
#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <linux/i2c.h>
#include <linux/i2c-dev.h>
#include <linux/input.h>
#include <poll.h>
#include <signal.h>
#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/socket.h>
#include <sys/un.h>
#include <time.h>
#include <unistd.h>

/* ---------- LED-Chips (Test L0g, 12.12.2026) ---------- */
#define CHIP_ADDR        0x3c
#define LEFT_NAME        "htr3212l"
#define RIGHT_NAME       "htr3212r"
struct led_bus_pair { int left; int right; };
static const struct led_bus_pair KNOWN_LED_BUSES[] = {
    { 11, 10 }, /* Odin 3 / Odin 3 Portal */
    {  3,  6 }, /* AYN Thor (3-003c = htr3212l, 6-003c = htr3212r) */
};
#define KNOWN_LED_BUS_COUNT ((int)(sizeof(KNOWN_LED_BUSES) / sizeof(KNOWN_LED_BUSES[0])))
#define CHANNELS         12            /* 4 RGB-LEDs je Stick */
#define PWM_FIRST_REG    0x0D          /* Kanal 1 */
#define PWM_UPDATE_REG   0x25          /* übernimmt die neuen Werte */
#define SHUTDOWN_REG     0x00          /* 0x01 = normal arbeiten, 0x00 = Ruhezustand (Test L0i, 14.12.2026) */
#define CHIP_AWAKE       0x01
#define LED_CONTROL_REG  0x32          /* Kanal 1, Kanal 12 = 0x3d */
#define LED_CONTROL_FULL 0x01          /* Kanal an, voller Strom: wie AYN nach "Kachel an", Besitzer will vollen Strom
                                          (Wechseltests 14.12.2026, LICHT_PLAN.md 17c). Einziger erlaubter Wert */

/* ---------- Controller (wie sticklab_mirror.c, plus Odin-Modus auf dem AYN Thor) ---------- */
#define PAD_VENDOR       0x2020
#define PAD_NAME_XBOX    "Xbox Wireless Controller"
#define PAD_PRODUCT_XBOX 0x0112
#define PAD_NAME_ODIN    "Odin Controller"
#define PAD_PRODUCT_ODIN 0x0111
#define VIRT_NAME        "StickLab Controller"   /* virtueller Controller von Curve mode */
#define MAX_INPUTS       4
#define RESCAN_MS        2000          /* neue Eingabegeräte suchen (z. B. Curve mode an/aus) */

/* ---------- Zeiten und Grenzen ---------- */
#define ACCEPT_LIMIT_MS  10000         /* so lange auf die App warten, dann Ende */
#define IDLE_LIMIT_MS    10000         /* Not-Aus: so lange ohne Nachricht der App, dann Ende (App schickt jede s) */
#define MIN_WRITE_GAP_MS 15            /* höchstens ca. 60 Bilder pro Sekunde an die Chips */
#define KEEP_AWAKE_MS    1000          /* Chips so oft aufwecken (U1): nach "Kachel aus" spätestens 1 s dunkel */
#define ERROR_RETRY_MS   500           /* nach einem Schreibfehler so oft neu versuchen (U2) */
#define ERROR_LIMIT_MS   60000         /* so lange Fehler aushalten (Standby), dann Ende; die App startet neu, sobald der
                                          Bildschirm wieder an ist (LightEngine.retryMotorIfDue) */
#define FRAME_SIZE       (1 + 2 * CHANNELS)
#define AXIS_SCALE       1000          /* Achsen an die App: -1000..1000 bzw. 0..1000 */

static volatile sig_atomic_t stop_requested = 0;

/* Im Fehlerzustand (Standby) nicht jeden der vielen Fehlversuche ins Protokoll schreiben */
static int report_write_errors = 1;

static void on_signal(int sig) { (void)sig; stop_requested = 1; }

static long long now_ms(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (long long)ts.tv_sec * 1000 + ts.tv_nsec / 1000000;
}

/* ---------- LED-Chip ---------- */

struct chip {
    int fd;
    int bus;
    uint8_t sent[CHANNELS];
    int ever_written;
};

/* Prüft, dass an <bus>-003c wirklich der erwartete LED-Chip sitzt (Name aus dem Kernel) */
static int chip_name_ok(int bus, const char *expected, int log_failure) {
    char path[64], name[32] = {0};
    snprintf(path, sizeof(path), "/sys/bus/i2c/devices/%d-00%02x/name", bus, CHIP_ADDR);
    FILE *f = fopen(path, "r");
    if (!f) { if (log_failure) printf("Chip %d: %s nicht lesbar\n", bus, path); return 0; }
    if (!fgets(name, sizeof(name), f)) name[0] = 0;
    fclose(f);
    name[strcspn(name, "\n")] = 0;
    if (strcmp(name, expected) != 0) { if (log_failure) printf("Chip %d: Name '%s' statt '%s'\n", bus, name, expected); return 0; }
    return 1;
}

/* Sucht ein bewiesenes Bus-Paar, an dem beide erwarteten LED-Chips sitzen */
static int find_led_buses(int *left_bus, int *right_bus) {
    for (int i = 0; i < KNOWN_LED_BUS_COUNT; i++) {
        int l = KNOWN_LED_BUSES[i].left;
        int r = KNOWN_LED_BUSES[i].right;
        if (chip_name_ok(l, LEFT_NAME, 0) && chip_name_ok(r, RIGHT_NAME, 0)) {
            *left_bus = l;
            *right_bus = r;
            printf("LED-Chips gefunden: links i2c-%d (%s), rechts i2c-%d (%s)\n", l, LEFT_NAME, r, RIGHT_NAME);
            return 1;
        }
    }
    printf("Kein bekanntes LED-Chip-Paar gefunden\n");
    return 0;
}

static int chip_open(struct chip *c, int bus, const char *expected) {
    char dev[32];
    memset(c, 0, sizeof(*c));
    c->fd = -1;
    c->bus = bus;
    if (!chip_name_ok(bus, expected, 1)) return -1;
    snprintf(dev, sizeof(dev), "/dev/i2c-%d", bus);
    c->fd = open(dev, O_RDWR | O_CLOEXEC);
    if (c->fd < 0) { printf("Chip %d: %s nicht offen: %s\n", bus, dev, strerror(errno)); return -1; }
    return 0;
}

/* Ein Register schreiben: eine eigene I2C-Nachricht mit Stopp danach (wie i2cset im Test L0g).
 * Mehrere Nachrichten in einem Aufruf lehnt die Leitung ab ("Transport endpoint is not connected", 12.12.2026) */
static int chip_write_register(struct chip *c, uint8_t reg, uint8_t value) {
    uint8_t buf[2] = { reg, value };
    struct i2c_msg msg = { .addr = CHIP_ADDR, .flags = 0, .len = 2, .buf = buf };
    struct i2c_rdwr_ioctl_data data = { .msgs = &msg, .nmsgs = 1 };
    if (ioctl(c->fd, I2C_RDWR, &data) < 0) {
        if (report_write_errors) printf("Chip %d: Register 0x%02x fehlgeschlagen: %s\n", c->bus, reg, strerror(errno));
        return -1;
    }
    return 0;
}

/* Chip aufwecken und alle Kanäle auf vollen Strom (feste Werte), danach Übernahme: falls LED_CONTROL erst mit 0x25
 * gilt (Vermutung), wirkt es so sofort. Die Helligkeitswerte bleiben, wie sie sind */
static int chip_wake(struct chip *c) {
    if (chip_write_register(c, SHUTDOWN_REG, CHIP_AWAKE) < 0) return -1;
    for (int ch = 0; ch < CHANNELS; ch++) {
        if (chip_write_register(c, (uint8_t)(LED_CONTROL_REG + ch), LED_CONTROL_FULL) < 0) return -1;
    }
    return chip_write_register(c, PWM_UPDATE_REG, 0);
}

/* Schreibt alle 12 Kanäle und danach das Übernahme-Register, je Register eine Nachricht.
 * Registernummern sind fest; aus der App kommen nur die Werte 0-255 */
static int chip_write(struct chip *c, const uint8_t values[CHANNELS]) {
    for (int ch = 0; ch < CHANNELS; ch++) {
        if (chip_write_register(c, (uint8_t)(PWM_FIRST_REG + ch), values[ch]) < 0) return -1;
    }
    if (chip_write_register(c, PWM_UPDATE_REG, 0) < 0) return -1;
    memcpy(c->sent, values, CHANNELS);
    c->ever_written = 1;
    return 0;
}

/* ---------- Eingabegeräte (nur mitlesen) ---------- */

struct axis { int code; int min; int max; int last; };

struct input {
    int fd;
    char path[32];
    struct axis axes[8];
    int naxes;
};

/* Achsen, die die App braucht: Sticks (links X/Y, rechts Z/RZ), Trigger (L2 = BRAKE, R2 = GAS),
 * Steuerkreuz (HAT0X/Y). Wie sticklab_mirror.c (R145, Messung 15.10.2026) */
static const int AXIS_CODES[] = { ABS_X, ABS_Y, ABS_Z, ABS_RZ, ABS_BRAKE, ABS_GAS, ABS_HAT0X, ABS_HAT0Y };
#define AXIS_COUNT ((int)(sizeof(AXIS_CODES) / sizeof(AXIS_CODES[0])))

static int is_trigger(int code) { return code == ABS_BRAKE || code == ABS_GAS; }

/* Ist das der Controller des Odin/Thor (Xbox- oder Odin-Modus) oder der virtuelle Controller von Curve mode? */
static int wanted_device(int fd) {
    char name[64] = {0};
    struct input_id id;
    if (ioctl(fd, EVIOCGNAME(sizeof(name) - 1), name) < 0) return 0;
    if (strcmp(name, VIRT_NAME) == 0) return 1;
    if (ioctl(fd, EVIOCGID, &id) < 0 || id.vendor != PAD_VENDOR) return 0;
    if (id.product == PAD_PRODUCT_XBOX && strcmp(name, PAD_NAME_XBOX) == 0) return 1;
    if (id.product == PAD_PRODUCT_ODIN && strcmp(name, PAD_NAME_ODIN) == 0) return 1;
    return 0;
}

static void input_read_axes(struct input *in) {
    in->naxes = 0;
    for (int i = 0; i < AXIS_COUNT; i++) {
        struct input_absinfo info;
        if (ioctl(in->fd, EVIOCGABS(AXIS_CODES[i]), &info) < 0 || info.maximum <= info.minimum) continue;
        struct axis *a = &in->axes[in->naxes++];
        a->code = AXIS_CODES[i];
        a->min = info.minimum;
        a->max = info.maximum;
        a->last = 0x7fffffff;
    }
}

static int input_is_open(struct input *inputs, int count, const char *path) {
    for (int i = 0; i < count; i++) if (strcmp(inputs[i].path, path) == 0) return 1;
    return 0;
}

/* Sucht neue passende Geräte unter /dev/input und öffnet sie nur zum Lesen (kein EVIOCGRAB) */
static int scan_inputs(struct input *inputs, int count) {
    DIR *dir = opendir("/dev/input");
    if (!dir) return count;
    struct dirent *e;
    while ((e = readdir(dir)) != NULL && count < MAX_INPUTS) {
        char path[32];
        if (strncmp(e->d_name, "event", 5) != 0) continue;
        snprintf(path, sizeof(path), "/dev/input/%s", e->d_name);
        if (input_is_open(inputs, count, path)) continue;
        int fd = open(path, O_RDONLY | O_NONBLOCK | O_CLOEXEC);
        if (fd < 0) continue;
        if (!wanted_device(fd)) { close(fd); continue; }
        struct input *in = &inputs[count++];
        in->fd = fd;
        snprintf(in->path, sizeof(in->path), "%s", path);
        input_read_axes(in);
        printf("Eingabe offen (nur lesen): %s, %d Achsen\n", path, in->naxes);
    }
    closedir(dir);
    return count;
}

static void close_input(struct input *inputs, int *count, int index) {
    printf("Eingabe zu: %s\n", inputs[index].path);
    close(inputs[index].fd);
    inputs[index] = inputs[*count - 1];
    (*count)--;
}

/* ---------- Socket zur App ---------- */

static int send_event(int client, char kind, int code, int value) {
    uint8_t msg[8];
    msg[0] = (uint8_t)kind;
    msg[1] = 0;
    msg[2] = (uint8_t)(code & 0xff);
    msg[3] = (uint8_t)((code >> 8) & 0xff);
    msg[4] = (uint8_t)(value & 0xff);
    msg[5] = (uint8_t)((value >> 8) & 0xff);
    msg[6] = (uint8_t)((value >> 16) & 0xff);
    msg[7] = (uint8_t)((value >> 24) & 0xff);
    return send(client, msg, sizeof(msg), MSG_NOSIGNAL | MSG_DONTWAIT) == (ssize_t)sizeof(msg) ? 0 : -1;
}

/* Achsenwert auf -1000..1000 (Sticks, Steuerkreuz) bzw. 0..1000 (Trigger) bringen */
static int normalize(const struct axis *a, int raw) {
    long range = (long)a->max - a->min;
    if (is_trigger(a->code)) return (int)(((long)(raw - a->min) * AXIS_SCALE) / range);
    return (int)(((long)(raw - a->min) * 2 * AXIS_SCALE) / range - AXIS_SCALE);
}

/* Liest alle wartenden Ereignisse eines Geräts und meldet Tasten (gedrückt/losgelassen) und geänderte Achsen.
 * Rückgabe -1: Gerät weg */
static int forward_events(struct input *in, int client) {
    struct input_event ev[32];
    for (;;) {
        ssize_t n = read(in->fd, ev, sizeof(ev));
        if (n < 0) return (errno == EAGAIN || errno == EWOULDBLOCK) ? 0 : -1;
        if (n == 0) return -1;
        for (int i = 0; i < (int)(n / sizeof(ev[0])); i++) {
            if (ev[i].type == EV_KEY && (ev[i].value == 0 || ev[i].value == 1)) {
                send_event(client, 'K', ev[i].code, ev[i].value);
            } else if (ev[i].type == EV_ABS) {
                for (int k = 0; k < in->naxes; k++) {
                    struct axis *a = &in->axes[k];
                    if (a->code != ev[i].code) continue;
                    int value = normalize(a, ev[i].value);
                    if (value != a->last) { a->last = value; send_event(client, 'A', a->code, value); }
                }
            }
        }
    }
}

static int open_server(const char *name) {
    int s = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0);
    if (s < 0) { perror("socket"); return -1; }
    struct sockaddr_un addr;
    memset(&addr, 0, sizeof(addr));
    addr.sun_family = AF_UNIX;
    size_t len = strlen(name);
    if (len == 0 || len >= sizeof(addr.sun_path) - 1) { printf("Socketname ungueltig\n"); close(s); return -1; }
    memcpy(addr.sun_path + 1, name, len);   /* abstrakter Namensraum: führende Null */
    socklen_t addr_len = (socklen_t)(offsetof(struct sockaddr_un, sun_path) + 1 + len);
    if (bind(s, (struct sockaddr *)&addr, addr_len) < 0) { perror("bind"); close(s); return -1; }
    if (listen(s, 1) < 0) { perror("listen"); close(s); return -1; }
    return s;
}

/* Wartet auf die App und prüft ihre Benutzernummer. Fremde Verbindungen werden sofort geschlossen */
static int accept_app(int server, uid_t uid) {
    long long deadline = now_ms() + ACCEPT_LIMIT_MS;
    while (!stop_requested) {
        long long left = deadline - now_ms();
        if (left <= 0) { printf("Keine App verbunden, Ende\n"); return -1; }
        struct pollfd p = { .fd = server, .events = POLLIN };
        if (poll(&p, 1, (int)left) <= 0) continue;
        int c = accept4(server, NULL, NULL, SOCK_CLOEXEC);
        if (c < 0) continue;
        struct ucred cred;
        socklen_t cl = sizeof(cred);
        if (getsockopt(c, SOL_SOCKET, SO_PEERCRED, &cred, &cl) == 0 && cred.uid == uid) {
            printf("App verbunden (uid %u)\n", (unsigned)uid);
            return c;
        }
        printf("Fremde Verbindung abgewiesen\n");
        close(c);
    }
    return -1;
}

/* ---------- Ausgabe an beide Chips (Wachhalten, Bilder, Fehler aushalten) ---------- */

struct output {
    uint8_t wanted[2 * CHANNELS];   /* letztes Bild der App (links, rechts) */
    int has_wanted;                 /* die App hat schon ein Bild geschickt */
    int dirty;                      /* wanted ist noch nicht (vollständig) an den Chips */
    long long last_write;           /* letztes geschriebenes Bild, für MIN_WRITE_GAP_MS */
    long long next_keep_awake;      /* nächstes Aufwecken (U1) */
    long long error_since;          /* 0 = kein Fehler, sonst Beginn der Fehlerphase (U2) */
    long long next_retry;           /* nächster Versuch in der Fehlerphase */
};

static int chips_wake(struct chip *left, struct chip *right) {
    return (chip_wake(left) < 0 || chip_wake(right) < 0) ? -1 : 0;
}

/* Fehlerphase beginnen: nicht mehr beenden, sondern später neu versuchen; nur der erste Fehler kommt ins Protokoll */
static void output_fail(struct output *o, long long now) {
    if (o->error_since == 0) {
        printf("Schreibfehler, versuche es alle %d ms weiter (höchstens %d s)\n", ERROR_RETRY_MS, ERROR_LIMIT_MS / 1000);
        o->error_since = now;
        report_write_errors = 0;
    }
    o->next_retry = now + ERROR_RETRY_MS;
}

/* Fehlerphase: Chips wieder erreichbar? Dann aufwecken und das letzte Bild neu schreiben lassen.
 * Rückgabe -1: zu lange ohne Erfolg, Ende */
static int output_retry(struct output *o, struct chip *left, struct chip *right, long long now) {
    if (now - o->error_since >= ERROR_LIMIT_MS) { printf("Chips %d s nicht erreichbar, Ende\n", ERROR_LIMIT_MS / 1000); return -1; }
    if (now < o->next_retry) return 0;
    if (chips_wake(left, right) < 0) { output_fail(o, now); return 0; }
    printf("Chips wieder erreichbar nach %lld ms, aufgeweckt\n", now - o->error_since);
    o->error_since = 0;
    report_write_errors = 1;
    o->dirty = o->has_wanted;
    o->next_keep_awake = now + KEEP_AWAKE_MS;
    return 0;
}

/* Ein Takt der Ausgabe: in der Fehlerphase nur neu versuchen, sonst regelmäßig aufwecken und neue Bilder schreiben
 * (höchstens alle MIN_WRITE_GAP_MS). Rückgabe -1: Ende */
static int output_step(struct output *o, struct chip *left, struct chip *right) {
    long long now = now_ms();
    if (o->error_since != 0) return output_retry(o, left, right, now);
    /* Jede Sekunde aufwecken und das letzte Bild neu schreiben: Schaltet AYN die Chips über die Kachel wieder ein, schreibt
     * es kurz seine eigene Farbe (dmesg set_brightness, 14.12.2026). Ein Effekt überschreibt sie sofort, eine feste Farbe
     * ändert sich aber nie und käme sonst nicht zurück */
    if (now >= o->next_keep_awake) {
        if (chips_wake(left, right) < 0) { output_fail(o, now); return 0; }
        o->next_keep_awake = now + KEEP_AWAKE_MS;
        o->dirty = o->has_wanted;
    }
    if (o->dirty && now - o->last_write >= MIN_WRITE_GAP_MS) {
        if (chip_write(left, o->wanted) < 0 || chip_write(right, o->wanted + CHANNELS) < 0) { output_fail(o, now); return 0; }
        o->dirty = 0;
        o->last_write = now;
    }
    return 0;
}

/* Wie lange poll höchstens warten darf, damit Bild, Aufwecken und Neuversuch pünktlich kommen */
static int output_wait_ms(const struct output *o) {
    if (o->error_since != 0) return ERROR_RETRY_MS;
    return o->dirty ? MIN_WRITE_GAP_MS : 200;
}

/* ---------- Hauptschleife ---------- */

static void run(struct chip *left, struct chip *right, int client) {
    struct input inputs[MAX_INPUTS];
    int ninputs = scan_inputs(inputs, 0);
    long long started = now_ms(), last_scan = started, last_message = started;
    uint8_t buf[FRAME_SIZE * 4];
    size_t have = 0;
    struct output out;
    memset(&out, 0, sizeof(out));   /* next_keep_awake = 0: gleich beim ersten Takt aufwecken */

    while (!stop_requested) {
        struct pollfd p[1 + MAX_INPUTS];
        p[0].fd = client;
        p[0].events = POLLIN;
        for (int i = 0; i < ninputs; i++) { p[1 + i].fd = inputs[i].fd; p[1 + i].events = POLLIN; }
        int wait = output_wait_ms(&out);
        if (poll(p, 1 + ninputs, wait) < 0 && errno != EINTR) break;

        if (p[0].revents & (POLLHUP | POLLERR)) { printf("App getrennt\n"); break; }
        if (p[0].revents & POLLIN) {
            ssize_t n = recv(client, buf + have, sizeof(buf) - have, 0);
            if (n <= 0) { printf("App getrennt\n"); break; }
            have += (size_t)n;
            last_message = now_ms();
            /* Nur ganze Bilder nehmen, das neueste gewinnt. 'Q' = Ende auf Wunsch der App, unbekanntes Byte = Ende */
            size_t pos = 0;
            while (have - pos > 0) {
                if (buf[pos] == 'Q') { printf("App: Ende\n"); stop_requested = 1; break; }
                if (buf[pos] != 'F') { printf("Unbekannte Nachricht, Ende\n"); stop_requested = 1; break; }
                if (have - pos < FRAME_SIZE) break;
                memcpy(out.wanted, buf + pos + 1, sizeof(out.wanted));
                out.has_wanted = 1;
                out.dirty = 1;
                pos += FRAME_SIZE;
            }
            memmove(buf, buf + pos, have - pos);
            have -= pos;
            if (stop_requested) break;   /* nach 'Q' kein wartendes Bild mehr schreiben */
        }
        for (int i = ninputs - 1; i >= 0; i--) {
            if ((p[1 + i].revents & POLLIN) && forward_events(&inputs[i], client) < 0) close_input(inputs, &ninputs, i);
            else if (p[1 + i].revents & (POLLHUP | POLLERR | POLLNVAL)) close_input(inputs, &ninputs, i);
        }
        if (output_step(&out, left, right) < 0) break;
        long long now = now_ms();
        if (now - last_scan >= RESCAN_MS) { ninputs = scan_inputs(inputs, ninputs); last_scan = now; }
        if (now - last_message >= IDLE_LIMIT_MS) { printf("Kein Lebenszeichen der App, Ende\n"); break; }
    }
    for (int i = 0; i < ninputs; i++) close(inputs[i].fd);
}

int main(int argc, char **argv) {
    setvbuf(stdout, NULL, _IOLBF, 0);
    if (argc != 4 || strcmp(argv[1], "run") != 0) {
        printf("Aufruf: %s run <socketname> <uid>\n", argv[0]);
        return 2;
    }
    char *end;
    long uid = strtol(argv[3], &end, 10);
    if (*end != 0 || uid < 10000 || uid > 0x7fffffff) { printf("uid ungueltig\n"); return 2; }

    signal(SIGTERM, on_signal);
    signal(SIGINT, on_signal);
    signal(SIGPIPE, SIG_IGN);

    struct chip left, right;
    int left_bus = -1, right_bus = -1;
    if (!find_led_buses(&left_bus, &right_bus) ||
        chip_open(&left, left_bus, LEFT_NAME) < 0 ||
        chip_open(&right, right_bus, RIGHT_NAME) < 0) {
        printf("Abbruch: LED-Chips nicht wie erwartet, nichts geschrieben\n");
        return 1;
    }
    int server = open_server(argv[2]);
    if (server < 0) return 1;
    printf("Bereit: %s\n", argv[2]);
    int client = accept_app(server, (uid_t)uid);
    close(server);
    if (client >= 0) {
        run(&left, &right, client);
        close(client);
    }
    /* Ende: alle LEDs aus (nur wenn wir geschrieben haben), danach stellt das Skript die Odin-Farbe her. Die Chips
     * bleiben wach und auf vollem Strom (U4, 14.12.2026): nichts zurückzustellen, andere LED_CONTROL-Werte gibt es nicht */
    uint8_t off[CHANNELS] = {0};
    if (left.ever_written) chip_write(&left, off);
    if (right.ever_written) chip_write(&right, off);
    close(left.fd);
    close(right.fd);
    printf("Ende:\n");
    return 0;
}
