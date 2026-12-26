// Porch: your parcels from 17TRACK, hand-drawn on your wrist.
//
// The list's title says what's arriving today; each row is a little cardboard box with a face that shows how its
// trip is going (wings on its way, riding in the van when it's out for delivery, sitting happily on the porch once
// delivered, bandaged when something went wrong). Select opens a parcel: its status on a coloured block, where it
// is, when it's due, the tracking number and every scan, newest first, grouped by day. A long press on Select asks
// 17TRACK again straight away. Your key and parcels are set in Porch's settings on your phone.
// Background updates: Porch can wake itself on a schedule (Settings), check, buzz if a parcel moved, and close.

#include <pebble.h>

#define MAX_PARCELS 12
#define MAX_EVENTS 16
#define C(color, bw) PBL_IF_COLOR_ELSE(color, bw)

enum { ST_NOT_FOUND, ST_INFO, ST_TRANSIT, ST_PICKUP, ST_OUT, ST_DELIVERED, ST_FAILED, ST_EXCEPTION, ST_EXPIRED };

typedef struct {
  char name[32];
  char line[28];
  char place[42];
  char eta[30];
  char number[52];
  uint8_t status;
  bool today;
} Parcel;

typedef struct {
  char day[20];
  char time[10];
  char text[92];
  char place[42];
} Event;

static Parcel s_parcels[MAX_PARCELS];
static int s_count = -1;            // -1: nothing heard yet
static int s_today;
static char s_error[60];
static bool s_refreshing;

static Event s_events[MAX_EVENTS];
static int s_ev_count = -1;         // -1: history not here yet
static int s_open = -1;             // the parcel the detail window shows

// ----- background updates: the watch wakes Porch on a schedule, it checks, buzzes if a parcel moved, and closes -----

enum { P_BG = 1, P_SEEN = 2 };
typedef struct { int16_t minutes; uint8_t daytime, battery, buzz; } Background;
typedef struct { uint32_t hash; uint8_t status; } Seen;
static Background s_bg = { 60, 1, 1, 1 };
static bool s_background;           // launched by a wake-up, not by you
static int s_rows_got;
static AppTimer *s_bg_timer;

static Window *s_main, *s_detail;
static MenuLayer *s_menu;
static Layer *s_scene;              // full-screen drawing when there's nothing to list (loading, empty, error)
static ScrollLayer *s_scroll;
static Layer *s_page;
static AppTimer *s_anim;
static int s_frame;

// ----- hand-drawn lines -----

// A small, steady wobble: the same line always wobbles the same way, so nothing shimmers between frames.
static int wob(int a, int b) { return ((a * 73 + b * 151 + 7) % 5 + 5) % 5 / 2 - 1; }

static void line(GContext *ctx, GPoint a, GPoint b) {
  GPoint m1 = GPoint(a.x + (b.x - a.x) / 3 + wob(a.x, b.y), a.y + (b.y - a.y) / 3 + wob(a.y, b.x));
  GPoint m2 = GPoint(a.x + 2 * (b.x - a.x) / 3 + wob(b.x, a.y), a.y + 2 * (b.y - a.y) / 3 + wob(b.y, a.x));
  graphics_draw_line(ctx, a, m1);
  graphics_draw_line(ctx, m1, m2);
  graphics_draw_line(ctx, m2, b);
}

static void poly(GContext *ctx, const GPoint *p, int n, GColor fill) {
  GPathInfo info = { .num_points = n, .points = (GPoint *)p };
  GPath *path = gpath_create(&info);
  graphics_context_set_fill_color(ctx, fill);
  gpath_draw_filled(ctx, path);
  gpath_destroy(path);
  for (int i = 0; i < n; i++) line(ctx, p[i], p[(i + 1) % n]);
}

static void dot(GContext *ctx, GPoint c, int r, GColor color) {
  graphics_context_set_fill_color(ctx, color);
  graphics_fill_circle(ctx, c, r);
}

static void ink(GContext *ctx, int width) {
  graphics_context_set_stroke_color(ctx, GColorBlack);
  graphics_context_set_stroke_width(ctx, width);
}

// Points on a grid of r/10 around c: S(x, y) with x, y in tenths of r.
#define S(dx, dy) GPoint(c.x + (dx) * r / 10, c.y + (dy) * r / 10)

// ----- the box and its moods -----

enum { FACE_HAPPY, FACE_JOY, FACE_SAD, FACE_PUZZLED, FACE_SLEEPY, FACE_PLAIN };

static void face(GContext *ctx, GPoint c, int r, int mood) {
  int e = r > 16 ? 2 : 1;
  GPoint le = S(-3, 1), re = S(3, 1);
  graphics_context_set_stroke_color(ctx, GColorBlack);
  switch (mood) {
    case FACE_JOY:      // ^ ^
      line(ctx, GPoint(le.x - 2, le.y + 1), GPoint(le.x, le.y - 1)); line(ctx, GPoint(le.x, le.y - 1), GPoint(le.x + 2, le.y + 1));
      line(ctx, GPoint(re.x - 2, re.y + 1), GPoint(re.x, re.y - 1)); line(ctx, GPoint(re.x, re.y - 1), GPoint(re.x + 2, re.y + 1));
      break;
    case FACE_SLEEPY:   // - -
      line(ctx, GPoint(le.x - 2, le.y), GPoint(le.x + 2, le.y)); line(ctx, GPoint(re.x - 2, re.y), GPoint(re.x + 2, re.y));
      break;
    case FACE_PUZZLED:  // one eye big
      dot(ctx, le, e, GColorBlack); dot(ctx, re, e + 1, GColorBlack);
      break;
    default:
      dot(ctx, le, e, GColorBlack); dot(ctx, re, e, GColorBlack);
  }
  GPoint m = S(0, 4);
  int w = r / 4 + 1;
  switch (mood) {
    case FACE_HAPPY: case FACE_JOY:
      line(ctx, GPoint(m.x - w, m.y - 1), GPoint(m.x, m.y + 1)); line(ctx, GPoint(m.x, m.y + 1), GPoint(m.x + w, m.y - 1));
      break;
    case FACE_SAD:
      line(ctx, GPoint(m.x - w, m.y + 1), GPoint(m.x, m.y - 1)); line(ctx, GPoint(m.x, m.y - 1), GPoint(m.x + w, m.y + 1));
      break;
    case FACE_PUZZLED:
      line(ctx, GPoint(m.x - w, m.y), GPoint(m.x + w, m.y + 1));
      break;
    case FACE_SLEEPY:
      dot(ctx, m, 1, GColorBlack);
      break;
    default:
      line(ctx, GPoint(m.x - w / 2, m.y), GPoint(m.x + w / 2, m.y));
  }
}

/** A cardboard box with a face, centred on c, about 2r wide. */
static void box(GContext *ctx, GPoint c, int r, int mood) {
  ink(ctx, r > 16 ? 2 : 1);
  GPoint lid[] = { S(-9, -5), S(-6, -9), S(6, -9), S(9, -5) };
  poly(ctx, lid, 4, C(GColorChromeYellow, GColorWhite));
  GPoint body[] = { S(-8, -5), S(8, -5), S(8, 7), S(-8, 7) };
  poly(ctx, body, 4, C(GColorRajah, GColorWhite));
  // packing tape down the middle of the lid
  graphics_context_set_fill_color(ctx, C(GColorPastelYellow, GColorLightGray));
  graphics_fill_rect(ctx, GRect(c.x - r / 8, c.y - r * 9 / 10 + 1, r / 4 + 1, r * 4 / 10), 0, GCornerNone);
  graphics_context_set_stroke_color(ctx, GColorBlack);
  face(ctx, GPoint(c.x, c.y), r, mood);
}

static void wing(GContext *ctx, GPoint c, int r, int side) {
  GPoint w[] = { S(8 * side, -2), S(15 * side, -9), S(14 * side, -3), S(17 * side, -4), S(12 * side, 3), S(8 * side, 2) };
  poly(ctx, w, 6, GColorWhite);
}

static void van(GContext *ctx, GPoint c, int r) {
  ink(ctx, r > 16 ? 2 : 1);
  GPoint back[] = { S(-14, -8), S(4, -8), S(4, 6), S(-14, 6) };
  poly(ctx, back, 4, C(GColorWhite, GColorWhite));
  GPoint cab[] = { S(4, -4), S(10, -4), S(14, 1), S(14, 6), S(4, 6) };
  poly(ctx, cab, 5, C(GColorPictonBlue, GColorLightGray));
  GPoint win[] = { S(6, -2), S(9, -2), S(12, 1), S(6, 1) };
  poly(ctx, win, 4, GColorWhite);
  // a box peeking out of the back window
  GPoint peek = S(-5, -2);
  box(ctx, peek, r * 4 / 10 + 1, FACE_JOY);
  ink(ctx, r > 16 ? 2 : 1);
  for (int i = 0; i < 2; i++) {
    GPoint wh = S(i ? 9 : -9, 7);
    dot(ctx, wh, r * 3 / 10 + 1, GColorBlack);
    dot(ctx, wh, r / 10 + 1, GColorLightGray);
  }
  // puffs behind
  graphics_context_set_stroke_color(ctx, GColorBlack);
  graphics_draw_circle(ctx, S(-17, 4), r / 6 + 1);
  graphics_draw_circle(ctx, S(-20, 1), r / 9 + 1);
}

static void steps(GContext *ctx, GPoint c, int r) {
  ink(ctx, r > 16 ? 2 : 1);
  GPoint top[] = { S(-12, 7), S(12, 7), S(12, 10), S(-12, 10) };
  poly(ctx, top, 4, C(GColorWindsorTan, GColorLightGray));
  GPoint low[] = { S(-15, 10), S(15, 10), S(15, 13), S(-15, 13) };
  poly(ctx, low, 4, C(GColorBulgarianRose, GColorDarkGray));
}

static void heart(GContext *ctx, GPoint c, int s) {
  dot(ctx, GPoint(c.x - s / 2, c.y), s / 2 + 1, C(GColorRed, GColorBlack));
  dot(ctx, GPoint(c.x + s / 2, c.y), s / 2 + 1, C(GColorRed, GColorBlack));
  GPoint v[] = { GPoint(c.x - s - 1, c.y + 1), GPoint(c.x + s + 1, c.y + 1), GPoint(c.x, c.y + s + 2) };
  GPathInfo info = { .num_points = 3, .points = v };
  GPath *p = gpath_create(&info);
  graphics_context_set_fill_color(ctx, C(GColorRed, GColorBlack));
  gpath_draw_filled(ctx, p);
  gpath_destroy(p);
}

static void mark(GContext *ctx, GPoint at, const char *s, int r) {
  graphics_context_set_text_color(ctx, GColorBlack);
  graphics_draw_text(ctx, s, fonts_get_system_font(r > 16 ? FONT_KEY_GOTHIC_24_BOLD : FONT_KEY_GOTHIC_14_BOLD),
                     GRect(at.x - 12, at.y - (r > 16 ? 16 : 10), 24, 28), GTextOverflowModeFill, GTextAlignmentCenter, NULL);
}

/** The doodle for a status, centred on c, about 2r across. */
static void doodle(GContext *ctx, int status, GPoint c, int r) {
  switch (status) {
    case ST_TRANSIT:
      ink(ctx, r > 16 ? 2 : 1);
      wing(ctx, c, r, -1); wing(ctx, c, r, 1);
      box(ctx, c, r, FACE_HAPPY);
      break;
    case ST_OUT:
      van(ctx, c, r);
      break;
    case ST_DELIVERED:
      steps(ctx, c, r);
      box(ctx, GPoint(c.x, c.y - r / 10), r * 8 / 10, FACE_JOY);
      heart(ctx, S(9, -10), r / 5 + 2);
      break;
    case ST_EXCEPTION: case ST_FAILED:
      box(ctx, c, r, FACE_SAD);
      // a sticking plaster across a corner, and a worried drop
      ink(ctx, r > 16 ? 2 : 1);
      { GPoint b[] = { S(2, -8), S(8, -2), S(6, 0), S(0, -6) }; poly(ctx, b, 4, C(GColorMelon, GColorWhite)); }
      dot(ctx, S(-11, -6), r / 8 + 1, C(GColorPictonBlue, GColorBlack));
      if (status == ST_FAILED) mark(ctx, S(13, -9), "!", r);
      break;
    case ST_PICKUP:
      box(ctx, c, r, FACE_HAPPY);
      ink(ctx, r > 16 ? 2 : 1);
      { GPoint pin[] = { S(10, -14), S(15, -14), S(15, -9), S(12, -5), S(10, -9) }; poly(ctx, pin, 5, C(GColorVividViolet, GColorBlack)); }
      break;
    case ST_INFO:
      box(ctx, c, r, FACE_PLAIN);
      ink(ctx, r > 16 ? 1 : 1);
      { GPoint tag[] = { S(-6, 1), S(-1, 1), S(-1, 5), S(-6, 5) }; poly(ctx, tag, 4, GColorWhite); }
      break;
    case ST_EXPIRED:
      box(ctx, c, r, FACE_SLEEPY);
      mark(ctx, S(11, -10), "z", r);
      break;
    default:
      box(ctx, c, r, FACE_PUZZLED);
      mark(ctx, S(11, -10), "?", r);
  }
}

static GColor status_color(int status) {
#ifdef PBL_COLOR
  switch (status) {
    case ST_DELIVERED: return GColorMayGreen;
    case ST_OUT: return GColorChromeYellow;
    case ST_TRANSIT: return GColorPictonBlue;
    case ST_PICKUP: return GColorLavenderIndigo;
    case ST_INFO: return GColorCeleste;
    case ST_FAILED: case ST_EXCEPTION: return GColorSunsetOrange;
    case ST_EXPIRED: return GColorLightGray;
    default: return GColorLightGray;
  }
#else
  (void)status;
  return GColorWhite;
#endif
}

// ----- the porch scene (loading, nothing yet, or something to fix) -----

static void porch(GContext *ctx, GRect b, int top) {
  ink(ctx, 2);
  int w = b.size.w, l = w / 6, rgt = w - w / 6;
  line(ctx, GPoint(l - 8, top + 14), GPoint(w / 2, top));
  line(ctx, GPoint(w / 2, top), GPoint(rgt + 8, top + 14));
  line(ctx, GPoint(l, top + 14), GPoint(l, top + 62));
  line(ctx, GPoint(rgt, top + 14), GPoint(rgt, top + 62));
  line(ctx, GPoint(l - 10, top + 62), GPoint(rgt + 10, top + 62));
  line(ctx, GPoint(l - 4, top + 68), GPoint(rgt + 4, top + 68));
}

static void cat(GContext *ctx, GPoint c) {
  ink(ctx, 2);
  graphics_context_set_fill_color(ctx, C(GColorDarkGray, GColorBlack));
  graphics_fill_rect(ctx, GRect(c.x - 14, c.y - 7, 28, 12), 6, GCornersAll);
  dot(ctx, GPoint(c.x + 12, c.y - 7), 7, C(GColorDarkGray, GColorBlack));
  GPoint e1[] = { GPoint(c.x + 6, c.y - 11), GPoint(c.x + 8, c.y - 18), GPoint(c.x + 12, c.y - 13) };
  GPoint e2[] = { GPoint(c.x + 13, c.y - 13), GPoint(c.x + 17, c.y - 18), GPoint(c.x + 18, c.y - 10) };
  poly(ctx, e1, 3, C(GColorDarkGray, GColorBlack)); poly(ctx, e2, 3, C(GColorDarkGray, GColorBlack));
  graphics_context_set_stroke_color(ctx, GColorBlack);
  graphics_context_set_stroke_width(ctx, 3);
  graphics_draw_line(ctx, GPoint(c.x - 14, c.y + 2), GPoint(c.x - 20, c.y - 6));
  graphics_context_set_text_color(ctx, GColorBlack);
  graphics_draw_text(ctx, "z", fonts_get_system_font(FONT_KEY_GOTHIC_14_BOLD), GRect(c.x + 18, c.y - 30, 12, 16), GTextOverflowModeFill, GTextAlignmentLeft, NULL);
  graphics_draw_text(ctx, "z", fonts_get_system_font(FONT_KEY_GOTHIC_18_BOLD), GRect(c.x + 24, c.y - 42, 14, 20), GTextOverflowModeFill, GTextAlignmentLeft, NULL);
}

static void key(GContext *ctx, GPoint c) {
  ink(ctx, 2);
  graphics_context_set_fill_color(ctx, C(GColorChromeYellow, GColorWhite));
  graphics_fill_circle(ctx, GPoint(c.x - 10, c.y), 8);
  graphics_draw_circle(ctx, GPoint(c.x - 10, c.y), 8);
  dot(ctx, GPoint(c.x - 10, c.y), 2, GColorWhite);
  line(ctx, GPoint(c.x - 2, c.y), GPoint(c.x + 16, c.y));
  line(ctx, GPoint(c.x + 10, c.y), GPoint(c.x + 10, c.y + 6));
  line(ctx, GPoint(c.x + 15, c.y), GPoint(c.x + 15, c.y + 5));
}

static void scene_draw(Layer *layer, GContext *ctx) {
  GRect b = layer_get_bounds(layer);
  graphics_context_set_fill_color(ctx, C(GColorPastelYellow, GColorWhite));
  graphics_fill_rect(ctx, b, 0, GCornerNone);
  int top = b.size.h / 2 - PBL_IF_ROUND_ELSE(60, 58);
  porch(ctx, b, top);
  GPoint floor = GPoint(b.size.w / 2, top + 54);
  const char *title, *sub;
  if (s_error[0]) {
    key(ctx, GPoint(floor.x, floor.y - 10));
    title = "Hmm."; sub = s_error;
  } else if (s_count < 0) {
    // the van trundles across the porch while 17TRACK is asked
    int span = b.size.w / 2;
    int x = b.size.w / 4 + (s_frame * 4) % span;
    van(ctx, GPoint(x, floor.y - 6), 9);
    title = "Checking the porch"; sub = "Asking 17TRACK\xe2\x80\xa6";
  } else {
    cat(ctx, GPoint(floor.x - 6, floor.y + 2));
    title = "Nothing here yet"; sub = "Add parcels in Porch's settings on your phone";
  }
  int ty = top + 74, pad = PBL_IF_ROUND_ELSE(22, 8);
  graphics_context_set_text_color(ctx, GColorBlack);
  graphics_draw_text(ctx, title, fonts_get_system_font(FONT_KEY_GOTHIC_24_BOLD), GRect(pad, ty, b.size.w - 2 * pad, 30), GTextOverflowModeTrailingEllipsis, GTextAlignmentCenter, NULL);
  graphics_draw_text(ctx, sub, fonts_get_system_font(FONT_KEY_GOTHIC_18), GRect(pad, ty + 26, b.size.w - 2 * pad, b.size.h - ty - 26), GTextOverflowModeWordWrap, GTextAlignmentCenter, NULL);
}

static void anim_tick(void *data) {
  s_anim = NULL;
  if (s_count >= 0 || s_error[0]) return;
  s_frame++;
  if (s_scene) layer_mark_dirty(s_scene);
  s_anim = app_timer_register(90, anim_tick, NULL);
}

static void update_main(void) {
  bool listing = s_count > 0;
  if (s_scene) layer_set_hidden(s_scene, listing);
  if (s_menu) {
    layer_set_hidden(menu_layer_get_layer(s_menu), !listing);
    menu_layer_reload_data(s_menu);
  }
  if (s_scene && !listing) layer_mark_dirty(s_scene);
  if (!listing && s_count < 0 && !s_error[0] && !s_anim) s_anim = app_timer_register(90, anim_tick, NULL);
}

// ----- the list -----

static uint16_t rows(MenuLayer *m, uint16_t section, void *ctx) { return s_count > 0 ? s_count : 0; }
static int16_t row_height(MenuLayer *m, MenuIndex *i, void *ctx) { return PBL_IF_ROUND_ELSE(menu_layer_is_index_selected(m, i) ? 62 : 44, (PBL_DISPLAY_HEIGHT > 200 ? 56 : 46)); }
static int16_t header_height(MenuLayer *m, uint16_t section, void *ctx) { return PBL_IF_ROUND_ELSE(54, 46); }

static void draw_header(GContext *ctx, const Layer *cell, uint16_t section, void *data) {
  GRect b = layer_get_bounds(cell);
  graphics_context_set_fill_color(ctx, C(GColorPastelYellow, GColorWhite));
  graphics_fill_rect(ctx, b, 0, GCornerNone);
  // a little roof over the title
  ink(ctx, 2);
  int cx = b.size.w / 2;
  line(ctx, GPoint(cx - 36, PBL_IF_ROUND_ELSE(18, 10)), GPoint(cx, PBL_IF_ROUND_ELSE(6, 1)));
  line(ctx, GPoint(cx, PBL_IF_ROUND_ELSE(6, 1)), GPoint(cx + 36, PBL_IF_ROUND_ELSE(18, 10)));
  graphics_context_set_text_color(ctx, GColorBlack);
  static char sub[40];
  if (s_refreshing) snprintf(sub, sizeof(sub), "Checking again\xe2\x80\xa6");
  else if (s_today == 1) snprintf(sub, sizeof(sub), "1 arriving today!");
  else if (s_today > 1) snprintf(sub, sizeof(sub), "%d arriving today!", s_today);
  else snprintf(sub, sizeof(sub), "Nothing today");
  int y = PBL_IF_ROUND_ELSE(12, 4);
  graphics_draw_text(ctx, "Porch", fonts_get_system_font(FONT_KEY_GOTHIC_18_BOLD), GRect(0, y, b.size.w, 20), GTextOverflowModeFill, GTextAlignmentCenter, NULL);
  graphics_draw_text(ctx, sub, fonts_get_system_font(FONT_KEY_GOTHIC_18_BOLD), GRect(0, y + 18, b.size.w, 22), GTextOverflowModeFill, GTextAlignmentCenter, NULL);
}

static void draw_row(GContext *ctx, const Layer *cell, MenuIndex *i, void *data) {
  if (i->row >= s_count) return;
  Parcel *p = &s_parcels[i->row];
  GRect b = layer_get_bounds(cell);
  bool sel = menu_cell_layer_is_highlighted(cell);
  graphics_context_set_fill_color(ctx, sel ? C(GColorPastelYellow, GColorWhite) : GColorWhite);
  graphics_fill_rect(ctx, b, 0, GCornerNone);
#ifdef PBL_COLOR
  if (p->today && p->status != ST_DELIVERED) {
    graphics_context_set_fill_color(ctx, GColorChromeYellow);
    graphics_fill_rect(ctx, GRect(0, 3, 4, b.size.h - 6), 2, GCornersRight);
  }
#endif
  int r = b.size.h > 50 ? 16 : 13;
  int left = PBL_IF_ROUND_ELSE(sel ? 26 : 34, 6);
  doodle(ctx, p->status, GPoint(left + r + 4, b.size.h / 2 + 1), r);
  int tx = left + 2 * r + 14;
  graphics_context_set_text_color(ctx, GColorBlack);
  graphics_draw_text(ctx, p->name, fonts_get_system_font(FONT_KEY_GOTHIC_18_BOLD), GRect(tx, b.size.h / 2 - 22, b.size.w - tx - 4, 22), GTextOverflowModeTrailingEllipsis, GTextAlignmentLeft, NULL);
  graphics_draw_text(ctx, p->eta[0] && p->status != ST_EXCEPTION && p->status != ST_FAILED ? p->eta : p->line,
                     fonts_get_system_font(FONT_KEY_GOTHIC_14), GRect(tx, b.size.h / 2, b.size.w - tx - 4, 18), GTextOverflowModeTrailingEllipsis, GTextAlignmentLeft, NULL);
#ifdef PBL_BW
  if (sel) {
    graphics_context_set_stroke_color(ctx, GColorBlack);
    graphics_draw_rect(ctx, GRect(1, 1, b.size.w - 2, b.size.h - 2));
  }
#endif
}

static void send_cmd(int cmd, int index) {
  DictionaryIterator *it;
  if (app_message_outbox_begin(&it) != APP_MSG_OK) return;
  dict_write_int32(it, MESSAGE_KEY_CMD, cmd);
  if (index >= 0) dict_write_int32(it, MESSAGE_KEY_INDEX, index);
  app_message_outbox_send();
}

static void open_detail(int index);

static void select_row(MenuLayer *m, MenuIndex *i, void *ctx) { open_detail(i->row); }

static void refresh_now(void) {
  s_refreshing = true;
  s_error[0] = 0;
  if (s_menu) layer_mark_dirty(menu_layer_get_layer(s_menu));
  send_cmd(2, -1);
  vibes_short_pulse();
}

static void select_long(MenuLayer *m, MenuIndex *i, void *ctx) { refresh_now(); }

// ----- the parcel page -----

static GFont f(const char *k) { return fonts_get_system_font(k); }
#define ALIGN PBL_IF_ROUND_ELSE(GTextAlignmentCenter, GTextAlignmentLeft)

static int text_h(const char *s, GFont font, int w) {
  return graphics_text_layout_get_content_size(s, font, GRect(0, 0, w, 2000), GTextOverflowModeWordWrap, GTextAlignmentLeft).h;
}

/** Lays out (and, with ctx, draws) the parcel page; returns its height. */
static int page_layout(GContext *ctx, int w) {
  if (s_open < 0 || s_open >= s_count) return 0;
  Parcel *p = &s_parcels[s_open];
  int pad = PBL_IF_ROUND_ELSE(24, 8), tw = w - 2 * pad, y = 0;
  int block = PBL_IF_ROUND_ELSE(104, 96);
  if (ctx) {
    graphics_context_set_fill_color(ctx, status_color(p->status));
    graphics_fill_rect(ctx, GRect(0, 0, w, block), 0, GCornerNone);
#ifdef PBL_BW
    graphics_context_set_stroke_color(ctx, GColorBlack);
    graphics_draw_line(ctx, GPoint(0, block - 1), GPoint(w, block - 1));
#endif
    doodle(ctx, p->status, GPoint(w / 2, PBL_IF_ROUND_ELSE(40, 34)), 20);
    graphics_context_set_text_color(ctx, GColorBlack);
    graphics_draw_text(ctx, p->line, f(FONT_KEY_GOTHIC_24_BOLD), GRect(pad - 4, block - 34, tw + 8, 30), GTextOverflowModeTrailingEllipsis, GTextAlignmentCenter, NULL);
  }
  y = block + 4;
  // name, where, when, number
  const char *labels[] = { "Parcel", "Now at", "When", "Tracking" };
  const char *values[] = { p->name, p->place, p->eta, p->number };
  for (int k = 0; k < 4; k++) {
    if (!values[k][0]) continue;
    int h = text_h(values[k], f(FONT_KEY_GOTHIC_18_BOLD), tw);
    if (ctx) {
      graphics_context_set_text_color(ctx, C(GColorWindsorTan, GColorBlack));
      graphics_draw_text(ctx, labels[k], f(FONT_KEY_GOTHIC_14), GRect(pad, y, tw, 16), GTextOverflowModeFill, ALIGN, NULL);
      graphics_context_set_text_color(ctx, GColorBlack);
      graphics_draw_text(ctx, values[k], f(FONT_KEY_GOTHIC_18_BOLD), GRect(pad, y + 13, tw, h + 4), GTextOverflowModeWordWrap, ALIGN, NULL);
    }
    y += 16 + h;
  }
  // the history: a wobbly line down the side with a dot per scan, grouped by day
  y += 6;
  if (ctx) {
    ink(ctx, 2);
    line(ctx, GPoint(pad, y), GPoint(w - pad, y));
    graphics_context_set_text_color(ctx, GColorBlack);
    graphics_draw_text(ctx, "History", f(FONT_KEY_GOTHIC_18_BOLD), GRect(pad, y + 2, tw, 22), GTextOverflowModeFill, ALIGN, NULL);
  }
  y += 26;
  if (s_ev_count < 0 || s_ev_count == 0) {
    const char *msg = s_ev_count < 0 ? "Fetching the scans\xe2\x80\xa6" : "No scans yet. Carriers add them once they have the parcel.";
    int h = text_h(msg, f(FONT_KEY_GOTHIC_14), tw);
    if (ctx) graphics_draw_text(ctx, msg, f(FONT_KEY_GOTHIC_14), GRect(pad, y, tw, h + 4), GTextOverflowModeWordWrap, GTextAlignmentLeft, NULL);
    return y + h + PBL_IF_ROUND_ELSE(50, 16);
  }
  const char *day = "";
  // round watches: the timeline sits further in, where the circle is wide enough
  pad = PBL_IF_ROUND_ELSE(34, pad); tw = w - 2 * pad;
  int ex = pad + 14, ew = w - ex - pad;
  for (int k = 0; k < s_ev_count; k++) {
    Event *e = &s_events[k];
    if (strcmp(e->day, day) != 0) {
      day = e->day;
      if (ctx) {
        graphics_context_set_text_color(ctx, C(GColorWindsorTan, GColorBlack));
        graphics_draw_text(ctx, day, f(FONT_KEY_GOTHIC_14_BOLD), GRect(pad, y, tw, 16), GTextOverflowModeFill, GTextAlignmentLeft, NULL);
      }
      y += 17;
    }
    static char head[60];
    snprintf(head, sizeof(head), "%s%s%s", e->time, e->place[0] ? " \xc2\xb7 " : "", e->place);
    int h1 = text_h(head, f(FONT_KEY_GOTHIC_14), ew), h2 = text_h(e->text, f(FONT_KEY_GOTHIC_14_BOLD), ew);
    if (ctx) {
      dot(ctx, GPoint(pad + 4, y + 8), 3, k == 0 ? status_color(s_parcels[s_open].status) : GColorBlack);
      graphics_context_set_stroke_color(ctx, GColorBlack);
      graphics_draw_circle(ctx, GPoint(pad + 4, y + 8), 3);
      if (k + 1 < s_ev_count) { ink(ctx, 1); line(ctx, GPoint(pad + 4, y + 12), GPoint(pad + 4, y + h1 + h2 + 6)); }
      graphics_context_set_text_color(ctx, GColorBlack);
      graphics_draw_text(ctx, e->text, f(FONT_KEY_GOTHIC_14_BOLD), GRect(ex, y, ew, h2 + 4), GTextOverflowModeWordWrap, GTextAlignmentLeft, NULL);
      graphics_draw_text(ctx, head, f(FONT_KEY_GOTHIC_14), GRect(ex, y + h2, ew, h1 + 4), GTextOverflowModeWordWrap, GTextAlignmentLeft, NULL);
    }
    y += h1 + h2 + 6;
  }
  return y + PBL_IF_ROUND_ELSE(50, 12);
}

static void page_draw(Layer *layer, GContext *ctx) {
  GRect b = layer_get_bounds(layer);
  graphics_context_set_fill_color(ctx, GColorWhite);
  graphics_fill_rect(ctx, b, 0, GCornerNone);
  page_layout(ctx, b.size.w);
}

static void relayout_page(void) {
  if (!s_page || !s_scroll) return;
  GRect wb = layer_get_bounds(window_get_root_layer(s_detail));
  int h = page_layout(NULL, wb.size.w);
  if (h < wb.size.h) h = wb.size.h;
  layer_set_frame(s_page, GRect(0, 0, wb.size.w, h));
  scroll_layer_set_content_size(s_scroll, GSize(wb.size.w, h));
  layer_mark_dirty(s_page);
}

static void detail_load(Window *w) {
  Layer *root = window_get_root_layer(w);
  GRect b = layer_get_bounds(root);
  s_scroll = scroll_layer_create(b);
  scroll_layer_set_click_config_onto_window(s_scroll, w);
  scroll_layer_set_shadow_hidden(s_scroll, true);
#ifdef PBL_ROUND
  scroll_layer_set_paging(s_scroll, true);
#endif
  s_page = layer_create(GRect(0, 0, b.size.w, b.size.h));
  layer_set_update_proc(s_page, page_draw);
  scroll_layer_add_child(s_scroll, s_page);
  layer_add_child(root, scroll_layer_get_layer(s_scroll));
  relayout_page();
}

static void detail_unload(Window *w) {
  layer_destroy(s_page); s_page = NULL;
  scroll_layer_destroy(s_scroll); s_scroll = NULL;
  s_open = -1;
}

static void open_detail(int index) {
  if (index < 0 || index >= s_count) return;
  s_open = index;
  s_ev_count = -1;
  send_cmd(3, index);
  window_stack_push(s_detail, true);
}

// ----- messages from the phone -----

static uint32_t hash(const char *t) { uint32_t h = 5381; while (*t) h = h * 33 + (uint8_t)*t++; return h; }

/** Plans the next wake-up (one at a time), after the chosen gap; at night it waits for 7 AM if you asked. */
static void schedule_next(void) {
  wakeup_cancel_all();
  if (s_bg.minutes <= 0) return;
  time_t t = time(NULL) + s_bg.minutes * 60;
  if (s_bg.daytime) {
    struct tm tm = *localtime(&t);
    if (tm.tm_hour < 7 || tm.tm_hour >= 22) {
      if (tm.tm_hour >= 22) { t += 24 * 3600; tm = *localtime(&t); }
      tm.tm_hour = 7; tm.tm_min = 3; tm.tm_sec = 0;
      t = mktime(&tm);
    }
  }
  // Another app may already wake the watch then: try a little later.
  for (int i = 0; i < 6 && wakeup_schedule(t, 0, false) < 0; i++) t += 90;
}

static void quit(void *data) { s_bg_timer = NULL; window_stack_pop_all(false); }

/** Remembers what each parcel says now. True if one moved somewhere worth a buzz since last time. */
static bool note_seen(void) {
  Seen old[MAX_PARCELS], now[MAX_PARCELS];
  int n_old = persist_exists(P_SEEN) ? persist_read_data(P_SEEN, old, sizeof(old)) / (int)sizeof(Seen) : 0;
  bool moved = false;
  for (int i = 0; i < s_count; i++) {
    Parcel *p = &s_parcels[i];
    now[i].hash = hash(p->number[0] ? p->number : p->name);
    now[i].status = p->status;
    bool alert = p->status == ST_OUT || p->status == ST_DELIVERED || p->status == ST_FAILED || p->status == ST_EXCEPTION;
    int was = -1;
    for (int k = 0; k < n_old; k++) if (old[k].hash == now[i].hash) { was = old[k].status; break; }
    if (alert && was >= 0 && was != p->status) moved = true;
  }
  if (s_count > 0) persist_write_data(P_SEEN, now, s_count * sizeof(Seen));
  return moved;
}

/** Everything's in: in the background, buzz if something moved (and stay a minute so you can look), else close. */
static void loaded(void) {
  bool moved = note_seen();
  if (!s_background) return;
  if (s_bg_timer) app_timer_cancel(s_bg_timer);
  if (moved && s_bg.buzz) { vibes_long_pulse(); s_bg_timer = app_timer_register(60000, quit, NULL); }
  else s_bg_timer = app_timer_register(300, quit, NULL);
}

static void copy(DictionaryIterator *it, uint32_t k, char *dst, size_t n) {
  Tuple *t = dict_find(it, k);
  if (t && t->type == TUPLE_CSTRING) { strncpy(dst, t->value->cstring, n - 1); dst[n - 1] = 0; }
}
static int32_t num(DictionaryIterator *it, uint32_t k, int32_t fallback) {
  Tuple *t = dict_find(it, k);
  return t ? t->value->int32 : fallback;
}

static void inbox(DictionaryIterator *it, void *ctx) {
  if (dict_find(it, MESSAGE_KEY_BG_MINUTES)) {
    s_bg.minutes = num(it, MESSAGE_KEY_BG_MINUTES, 60);
    s_bg.daytime = num(it, MESSAGE_KEY_BG_DAYTIME, 1) != 0;
    s_bg.battery = num(it, MESSAGE_KEY_BG_BATTERY, 1) != 0;
    s_bg.buzz = num(it, MESSAGE_KEY_BG_BUZZ, 1) != 0;
    persist_write_data(P_BG, &s_bg, sizeof(s_bg));
    schedule_next();
    return;
  }
  Tuple *err = dict_find(it, MESSAGE_KEY_ERR);
  if (err) {
    copy(it, MESSAGE_KEY_ERR, s_error, sizeof(s_error));
    s_refreshing = false;
    if (s_background) { if (s_bg_timer) app_timer_cancel(s_bg_timer); s_bg_timer = app_timer_register(300, quit, NULL); }
    if (s_count > 0) { s_error[0] = 0; vibes_double_pulse(); }  // keep showing what we had
    update_main();
    return;
  }
  if (dict_find(it, MESSAGE_KEY_COUNT)) {
    s_count = num(it, MESSAGE_KEY_COUNT, 0);
    if (s_count > MAX_PARCELS) s_count = MAX_PARCELS;
    s_today = num(it, MESSAGE_KEY_TODAY, 0);
    s_error[0] = 0;
    s_refreshing = false;
    for (int i = 0; i < s_count; i++) { s_parcels[i].name[0] = 0; s_parcels[i].status = ST_NOT_FOUND; strcpy(s_parcels[i].line, "\xe2\x80\xa6"); }
    s_rows_got = 0;
    update_main();
    if (s_count == 0) loaded();
    return;
  }
  int i = num(it, MESSAGE_KEY_INDEX, -1);
  if (i < 0 || i >= MAX_PARCELS) return;
  if (dict_find(it, MESSAGE_KEY_EV_COUNT)) {
    if (i != s_open) return;
    s_ev_count = num(it, MESSAGE_KEY_EV_COUNT, 0);
    if (s_ev_count > MAX_EVENTS) s_ev_count = MAX_EVENTS;
    for (int k = 0; k < s_ev_count; k++) s_events[k].text[0] = 0;
    relayout_page();
    return;
  }
  if (dict_find(it, MESSAGE_KEY_EV_INDEX)) {
    int k = num(it, MESSAGE_KEY_EV_INDEX, -1);
    if (i != s_open || k < 0 || k >= MAX_EVENTS) return;
    Event *e = &s_events[k];
    copy(it, MESSAGE_KEY_EV_DAY, e->day, sizeof(e->day));
    copy(it, MESSAGE_KEY_EV_TIME, e->time, sizeof(e->time));
    copy(it, MESSAGE_KEY_EV_TEXT, e->text, sizeof(e->text));
    copy(it, MESSAGE_KEY_EV_PLACE, e->place, sizeof(e->place));
    relayout_page();
    return;
  }
  Parcel *p = &s_parcels[i];
  copy(it, MESSAGE_KEY_NAME, p->name, sizeof(p->name));
  copy(it, MESSAGE_KEY_LINE, p->line, sizeof(p->line));
  copy(it, MESSAGE_KEY_PLACE, p->place, sizeof(p->place));
  copy(it, MESSAGE_KEY_ETA, p->eta, sizeof(p->eta));
  copy(it, MESSAGE_KEY_NUMBER, p->number, sizeof(p->number));
  p->status = num(it, MESSAGE_KEY_STATUS, ST_NOT_FOUND);
  p->today = num(it, MESSAGE_KEY_IS_TODAY, 0) != 0;
  if (s_menu) menu_layer_reload_data(s_menu);
  if (i == s_open) relayout_page();
  if (++s_rows_got == s_count) loaded();
}

// ----- demo (PORCH_DEMO=1 pebble build): sample parcels, touring the screens for screenshots -----

#ifdef PORCH_DEMO
static void demo_parcel(int i, const char *name, int st, const char *line, const char *place, const char *eta, const char *number, bool today) {
  Parcel *p = &s_parcels[i];
  strcpy(p->name, name); strcpy(p->line, line); strcpy(p->place, place); strcpy(p->eta, eta); strcpy(p->number, number);
  p->status = st; p->today = today;
}
static void demo_events(void) {
  static const char *ev[][4] = {
    { "Today", "9:12 AM", "Out for delivery", "Chicago, IL" },
    { "Today", "5:40 AM", "Arrived at delivery station", "Chicago, IL" },
    { "Yesterday", "11:03 PM", "Departed facility", "Hodgkins, IL" },
    { "Yesterday", "2:17 PM", "Arrived at facility", "Hodgkins, IL" },
    { "Mon, Dec 22", "6:50 PM", "Picked up by the carrier", "Louisville, KY" },
    { "Mon, Dec 22", "9:01 AM", "Label created", "" },
  };
  s_ev_count = 6;
  for (int k = 0; k < 6; k++) { strcpy(s_events[k].day, ev[k][0]); strcpy(s_events[k].time, ev[k][1]); strcpy(s_events[k].text, ev[k][2]); strcpy(s_events[k].place, ev[k][3]); }
}
static void load_demo(void) {
  s_count = 6; s_today = 2;
  demo_parcel(0, "New boots", ST_OUT, "Out for delivery", "Chicago, IL", "Arriving today", "1Z999AA10123456784", true);
  demo_parcel(1, "Coffee beans", ST_TRANSIT, "On its way", "Hodgkins, IL", "Arriving today", "9400111899223197428490", true);
  demo_parcel(2, "Pebble straps", ST_DELIVERED, "Delivered", "Front porch", "Delivered yesterday", "773456789012", false);
  demo_parcel(3, "Mystery gift", ST_INFO, "Label made", "", "Arriving Mon, Dec 29", "TBA312345678901", false);
  demo_parcel(4, "Lamp", ST_EXCEPTION, "Problem", "Memphis, TN", "", "794612345678", false);
  demo_parcel(5, "Socks", ST_NOT_FOUND, "Waiting for the carrier", "", "", "LX123456789US", false);
}
static int s_demo_step;
static void demo_tick(void *data) {
  s_demo_step++;
  if (s_demo_step == 1) open_detail(0), demo_events(), relayout_page();
  else if (s_demo_step == 2) scroll_layer_set_content_offset(s_scroll, GPoint(0, -150), false);
  else if (s_demo_step == 3) { window_stack_pop(false); open_detail(2); s_ev_count = 0; relayout_page(); }
  else if (s_demo_step == 4) { window_stack_pop(false); open_detail(4); s_ev_count = 0; relayout_page(); }
  else if (s_demo_step == 5) { window_stack_pop(false); MenuIndex mi = { 0, 4 }; menu_layer_set_selected_index(s_menu, mi, MenuRowAlignCenter, false); }
  if (s_demo_step < 5) app_timer_register(8000, demo_tick, NULL);
}
#endif

// ----- windows -----

static void main_load(Window *w) {
  Layer *root = window_get_root_layer(w);
  GRect b = layer_get_bounds(root);
  s_menu = menu_layer_create(b);
  menu_layer_set_callbacks(s_menu, NULL, (MenuLayerCallbacks){
    .get_num_rows = rows, .get_cell_height = row_height, .get_header_height = header_height,
    .draw_header = draw_header, .draw_row = draw_row, .select_click = select_row, .select_long_click = select_long,
  });
  menu_layer_set_normal_colors(s_menu, GColorWhite, GColorBlack);
  menu_layer_set_highlight_colors(s_menu, C(GColorPastelYellow, GColorWhite), GColorBlack);
  menu_layer_set_click_config_onto_window(s_menu, w);
  layer_add_child(root, menu_layer_get_layer(s_menu));
  s_scene = layer_create(b);
  layer_set_update_proc(s_scene, scene_draw);
  layer_add_child(root, s_scene);
  update_main();
}

static void main_unload(Window *w) {
  if (s_anim) { app_timer_cancel(s_anim); s_anim = NULL; }
  layer_destroy(s_scene); s_scene = NULL;
  menu_layer_destroy(s_menu); s_menu = NULL;
}

static void init(void) {
  s_detail = window_create();
  window_set_window_handlers(s_detail, (WindowHandlers){ .load = detail_load, .unload = detail_unload });
  s_main = window_create();
  window_set_window_handlers(s_main, (WindowHandlers){ .load = main_load, .unload = main_unload });
#ifdef PORCH_DEMO
  load_demo();
#endif
  window_stack_push(s_main, true);
#ifdef PORCH_DEMO
  update_main();
  app_timer_register(8000, demo_tick, NULL);
#else
  if (persist_exists(P_BG)) persist_read_data(P_BG, &s_bg, sizeof(s_bg));
  s_background = launch_reason() == APP_LAUNCH_WAKEUP;
  schedule_next();  // keeps the chain of wake-ups going, whoever opened Porch
  if (s_background) {
    BatteryChargeState b = battery_state_service_peek();
    if (s_bg.battery && b.charge_percent < 20 && !b.is_charging) { s_bg_timer = app_timer_register(0, quit, NULL); return; }
    s_bg_timer = app_timer_register(60000, quit, NULL);  // no answer from the phone in a minute: close anyway
  }
  app_message_register_inbox_received(inbox);
  app_message_open(1024, 64);
#endif
}

static void deinit(void) {
  window_destroy(s_detail);
  window_destroy(s_main);
}

int main(void) {
  init();
  app_event_loop();
  deinit();
}
