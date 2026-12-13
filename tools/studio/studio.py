"""Local desktop editor for FullReader chapter scripts. No server or web view."""

import copy
import os
import queue
import secrets
import sys
import threading
import tkinter as tk
from pathlib import Path
from tkinter import filedialog, messagebox, ttk

from editor import (
    DIRECTIONS, ENGLISH_DIRECTIONS, NARRATOR, UNNAMED, STYLES, VOICE_LABELS, actor_voices, actor_example,
    matching_rows, needs_review, read_script, save_script, update_line,
)
from runtime import FILES, RenderJob, cached_model, find_python
from example_audio import packaged_example, preview_clip, save_example, unpack_example
from book_ui import BookBrowser
from books import BOOK_TYPES, BookSession, find_java
from pairing import pair_plans, undo_pairing
from pair_ui import PairReview
from render import take_key
from widgets import PAPER, WHITE, INK, MUTED, LINE, TEAL, SOFT, AMBER, FONT, label, button, row, field


class Studio:
    def __init__(self, root, initial=None):
        self.root = root
        root.title("FullReader 配音台")
        root.configure(bg=PAPER)
        self.icon = tk.PhotoImage(width=32, height=32)
        self.icon.put(TEAL, to=(0, 0, 32, 32))
        for i, height in enumerate((6, 14, 24, 10, 18, 6)):
            x = 5 + i*4
            self.icon.put("#f6e1b1", to=(x, 16-height//2, x+2, 16+height//2))
        root.iconphoto(True, self.icon)
        root.geometry("1130x760")
        root.minsize(945, 680)
        self.data, self.path, self.current = None, None, None
        self.dirty = self.loading = False
        self.is_example = False
        self.job = None
        self.events = queue.Queue()
        self.filter = "全部"
        self.search = tk.StringVar()
        self.speaker = tk.StringVar()
        self.voice = tk.StringVar()
        self.pause, self.gain = tk.StringVar(), tk.StringVar()
        self.whole = tk.BooleanVar(value=True)
        self.offline = tk.BooleanVar(value=bool(find_python() and cached_model()))
        self.ambience = tk.BooleanVar()
        self.controls = []
        self.last_output = None
        self.books = BookBrowser(self)
        self._style()
        self._layout()
        self.search.trace_add("write", lambda *_: self._filter(self.filter))
        root.bind("<Control-o>", lambda _: self.open())
        root.bind("<Control-l>", lambda _: self.books.switch())
        root.bind("<Control-s>", lambda _: self.save())
        root.bind("<Control-Return>", lambda _: self.render(True))
        root.protocol("WM_DELETE_WINDOW", self.close)
        self.root.after(100, self.poll)
        book = initial and Path(initial).suffix.lower() in BOOK_TYPES
        if not self.load(FILES / "examples/rain_scene.json" if book or not initial else initial,
                         example=bool(book or not initial)):
            self.load(FILES / "examples/rain_scene.json", example=True)
        if book:
            root.after_idle(lambda: self.books.open(initial))

    def _style(self):
        s = ttk.Style()
        s.theme_use("clam")
        s.configure("Treeview", background=WHITE, fieldbackground=WHITE, foreground=INK,
                    font=(FONT, 10), borderwidth=0, rowheight=35, relief="flat")
        s.configure("Treeview.Heading", font=(FONT, 9), foreground=MUTED, background="#f0f3ef",
                    relief="flat", padding=(7, 5))
        s.map("Treeview", background=[("selected", TEAL)], foreground=[("selected", WHITE)])
        s.configure("TCombobox", padding=5, arrowsize=14, fieldbackground=WHITE, foreground=INK,
                    bordercolor=LINE, lightcolor=LINE, darkcolor=LINE, arrowcolor=TEAL)
        s.map("TCombobox", fieldbackground=[("readonly", WHITE)])
        s.configure("TCheckbutton", background=WHITE, foreground=MUTED, font=(FONT, 9))
        s.map("TCheckbutton", background=[("active", WHITE)])
        s.configure("Horizontal.TProgressbar", troughcolor=PAPER, background=TEAL, borderwidth=0)
        s.configure("TEntry", padding=5, fieldbackground=WHITE, bordercolor=LINE)
        self.root.option_add("*TCombobox*Listbox.font", (FONT, 10))

    def _layout(self):
        top = tk.Frame(self.root, bg=PAPER, padx=24, pady=14)
        top.pack(fill="x")
        logo = tk.Canvas(top, bg=TEAL, width=42, height=42, highlightthickness=0)
        logo.pack(side="left", padx=(0, 12))
        for i, h in enumerate([7, 16, 29, 13, 22, 8]):
            logo.create_line(9 + i*5, 21 - h/2, 9 + i*5, 21 + h/2, width=2.5, fill="#f6e1b1", capstyle="round")
        name = tk.Frame(top, bg=PAPER)
        name.pack(side="left")
        label(name, "FullReader 配音台", 14, bold=True).pack(anchor="w")
        self.subtitle = label(name, size=9, color=MUTED)
        self.subtitle.pack(anchor="w")
        self.save_btn = button(top, "保存脚本副本", self.save)
        self.save_btn.pack(side="right")
        self.open_btn = button(top, "打开书籍或脚本…", self.open)
        self.open_btn.pack(side="right", padx=9)
        self.chapter_btn = button(top, "选择章节", self.books.switch)

        bottom = tk.Frame(self.root, bg=WHITE, padx=22, pady=12)
        bottom.pack(side="bottom", fill="x")
        self.make_btn = button(bottom, "生成本章配音", lambda: self.render(False), primary=True)
        self.make_btn.pack(side="right")
        self.preview_btn = button(bottom, "试听本句", lambda: self.render(True))
        self.preview_btn.pack(side="right", padx=9)
        self.options = tk.Frame(bottom, bg=WHITE)
        self.options.pack(side="right", padx=10)
        ttk.Checkbutton(self.options, text="仅用本地模型", variable=self.offline).pack(side="left")
        ttk.Checkbutton(self.options, text="雨声", variable=self.ambience, command=self._ambient).pack(side="left", padx=6)
        self.progress = ttk.Progressbar(bottom, length=130, mode="determinate")
        self.note = label(bottom, size=9, color=MUTED, wraplength=408, justify="left")
        self.note.pack(side="left", fill="x", expand=True)
        body = tk.Frame(self.root, bg=PAPER)
        body.pack(fill="both", expand=True, padx=22, pady=(0, 16))
        body.columnconfigure(0, weight=11, uniform="pane")
        body.columnconfigure(1, weight=10, uniform="pane")
        body.rowconfigure(0, weight=1)
        left = tk.Frame(body, bg=WHITE, padx=17, pady=14)
        left.grid(row=0, column=0, sticky="nsew", padx=(0, 7))
        right = tk.Frame(body, bg=WHITE, padx=18, pady=14)
        right.grid(row=0, column=1, sticky="nsew", padx=(7, 0))
        self._list(left)
        self._line_panel(right)
        self.controls = [self.open_btn, self.chapter_btn, self.save_btn, self.preview_btn]

    def _list(self, parent):
        head = row(parent, 0)
        self.summary = label(head, "台词", 12, bold=True)
        self.summary.pack(side="left")
        search = ttk.Entry(head, width=15, textvariable=self.search, font=(FONT, 9))
        search.pack(side="right")
        label(head, "查找", 9, MUTED).pack(side="right", padx=5)
        bar = row(parent, 12)
        self.tabs = {}
        for key in ("全部", "对白", "待确认"):
            tab = button(bar, key, lambda k=key: self._filter(k), small=True)
            tab.pack(side="left", padx=(0, 6))
            self.tabs[key] = tab
        self.pair_btn = button(bar, "双人校对", self.review_pair, small=True)
        self.undo_btn = button(bar, "撤销", self.undo_pair, small=True)
        self.tabs["复听"] = button(bar, "复听", lambda: self._filter("复听"), small=True)
        frame = tk.Frame(parent, bg=WHITE)
        frame.pack(fill="both", expand=True, pady=(12, 0))
        tree = self.tree = ttk.Treeview(frame, columns=("no", "name", "line"), show="headings",
                                         selectmode="browse", height=8)
        for key, title, width in (("no", "序号", 56), ("name", "角色", 88), ("line", "朗读文本", 218)):
            tree.heading(key, text=title, anchor="w")
            tree.column(key, width=width, minwidth=40, stretch=key == "line", anchor="w")
        scroll = ttk.Scrollbar(frame, orient="vertical", command=tree.yview)
        tree.configure(yscrollcommand=scroll.set)
        scroll.pack(side="right", fill="y")
        tree.pack(fill="both", expand=True)
        tree.tag_configure("review", foreground=AMBER, background="#fff2df")
        tree.tag_configure("actor", foreground=TEAL, background="#f1f7f3")
        tree.tag_configure("narration", foreground=MUTED)
        tree.bind("<<TreeviewSelect>>", self._select)
        self.list_note = label(parent, size=9, color=MUTED)
        self.list_note.pack(fill="x", pady=(7, 0))

    def _line_panel(self, parent):
        self.empty = tk.Frame(parent, bg=WHITE)
        self.empty_text = label(self.empty, size=12, color=MUTED, bold=True, justify="center")
        self.empty_text.place(relx=.5, rely=.45, anchor="center")
        button(self.empty, "返回全部台词", self._clear_filters).place(relx=.5, rely=.57, anchor="center")
        head = row(parent, 0)
        self.line_title = label(head, size=12, bold=True)
        self.line_title.pack(side="left")
        self.confirm_btn = button(head, "确认这句", self.confirm, small=True)
        self.confirm_btn.pack(side="right")
        label(parent, "原文", 9, MUTED).pack(anchor="w", pady=(9, 1))
        self.original = tk.Text(parent, height=2, wrap="char", bg=WHITE, fg=MUTED,
                                bd=0, width=24, font=(FONT, 10))
        self.original.pack(fill="x")
        names = row(parent, 8)
        for i, (title, var) in enumerate((("说话人", self.speaker), ("音色", self.voice))):
            names.columnconfigure(i, weight=1, uniform="cast")
            label(names, title, 9, MUTED).grid(row=0, column=i, sticky="w")
            entry = ttk.Combobox(names, textvariable=var, width=12, font=(FONT, 10))
            entry.grid(row=1, column=i, sticky="ew", padx=(0, 8 if not i else 0), pady=(2, 0))
            if i:
                entry.configure(values=list(VOICE_LABELS.values()), state="readonly")
            else:
                self.actor_box = entry
                entry.bind("<<ComboboxSelected>>", self._actor)
        ttk.Checkbutton(parent, text="换音色时同步本章同一角色", variable=self.whole).pack(anchor="w", pady=(5, 0))
        label(parent, "朗读文本", 9, MUTED).pack(anchor="w", pady=(9, 3))
        self.words = field(parent, 2)
        self.words.pack(fill="both", expand=True)
        emot = row(parent, 12)
        self.emotions = {}
        for key, name in STYLES.items():
            item = button(emot, name, lambda k=key: self._emotion(k, True), small=True)
            item.pack(side="left", expand=True, fill="x", padx=(0, 3))
            self.emotions[key] = item
        label(parent, "表演提示", 9, MUTED).pack(anchor="w", pady=(10, 3))
        self.direction = field(parent, 2)
        self.direction.pack(fill="both", expand=True)
        options = row(parent, 12)
        for title, var in (("停顿 ms", self.pause), ("增益 dB", self.gain)):
            label(options, title, 9, MUTED).pack(side="left")
            ttk.Entry(options, textvariable=var, width=5, font=(FONT, 10)).pack(side="left", padx=(3, 10))
        self.retake = button(options, "换个读法", self._retake, small=True)
        self.retake.pack(side="right")

    def _clear_filters(self):
        self.loading = True
        self.search.set("")
        self.loading = False
        self._filter("全部")

    def _ambient(self):
        if self.ambience.get():
            self.data["ambience"] = "rain"
        else:
            self.data.pop("ambience", None)
        self._dirty()

    def _dirty(self):
        self.dirty = True
        self.root.title("• FullReader 配音台")

    def _update_summary(self):
        cues = self.data["cues"]
        people = len({r["speaker"] for r in cues if r["speaker"]})
        self.summary.configure(text=f"{len(cues)} 句  ·  {people} 位角色")
        unknown = sum(1 for r in cues if needs_review(r))
        self.tabs["待确认"].configure(text=f"待确认  {unknown}")
        self.list_note.configure(text="浅橙色标记未署名、推测或共用音色的对白。" if unknown else "旁白和对白都可逐句调整，原文会保留。")
        if unknown and pair_plans(self.data):
            self.pair_btn.pack(side="left", padx=(0, 6))
        else:
            self.pair_btn.pack_forget()
        if self.last_group:
            self.undo_btn.pack(side="left")
        else:
            self.undo_btn.pack_forget()
        if self.pace_notes or self.filter == "复听":
            self.tabs["复听"].configure(text=f"复听 {len(self.pace_notes)}")
            self.tabs["复听"].pack(side="right")
        else:
            self.tabs["复听"].pack_forget()
        if self.filter == "复听":
            self.list_note.configure(text="仅按录音语速提醒，台词与停顿均不会被自动改动。")

    def review_pair(self):
        if not self._commit():
            return
        plans = pair_plans(self.data)
        if not plans:
            self._update_summary()
            return
        proposal = PairReview(self.root, self.data, plans, self.current).get()
        if not proposal:
            return
        self.last_group = proposal.apply(self.data)
        self._dirty()
        self.current = None
        self._filter(self.filter)
        self.note.configure(text=f"已分配 {len(self.last_group)} 句对白，原文和表演提示保持不变。")

    def undo_pair(self):
        if not self.last_group or not self._commit():
            return
        try:
            undo_pairing(self.data, self.last_group)
        except ValueError as exc:
            messagebox.showinfo("保留新修改", str(exc), parent=self.root)
            self.last_group = None
            self.undo_btn.pack_forget()
            return
        first, *_ = self.last_group[0]
        self.last_group = None
        self.current = None
        self._dirty()
        self._filter(self.filter)
        if self.tree.exists(str(first)):
            self.tree.selection_set(str(first))
            self.tree.see(str(first))
        self.note.configure(text="已撤销上一次双人分配。")

    def _values(self, i):
        r = self.data["cues"][i]
        name = r["speaker"] or (UNNAMED if r.get("dialogue") else NARRATOR)
        tag = "review" if needs_review(r) else ("actor" if r["speaker"] else "narration")
        return dict(values=(f"  {i+1:02d}", name, r["text"].replace("\n", " ")[:120]), tags=(tag,))

    def _filter(self, category):
        if self.loading or not self.data or not self._commit():
            return
        self.filter = category
        self.loading = True
        for key, btn in self.tabs.items():
            btn.configure(bg=TEAL if key == category else SOFT, fg=WHITE if key == category else TEAL)
        visible = list(matching_rows(self.data, category, self.search.get()))
        if category == "复听":
            visible = [i for i in visible if i in self.pace_notes]
        old = self.tree.get_children()
        if old:
            self.tree.delete(*old)
        for i in visible:
            self.tree.insert("", "end", iid=str(i), **self._values(i))
        self._update_summary()
        if visible:
            self.empty.place_forget()
            if not self.job:
                self.preview_btn.configure(state="normal")
            i = self.current if self.current in visible else visible[0]
            self.tree.selection_set(str(i))
            self.tree.see(str(i))
            self._show(i)
        else:
            self.list_note.configure(text="没有匹配的台词。切换到「全部」或清空查找内容。")
            self.current = None
            self.empty_text.configure(text="本章已核对完毕" if category == "待确认" and not self.search.get()
                                      else "没有匹配的台词")
            self.empty.place(x=0, y=0, relwidth=1, relheight=1)
            self.empty.lift()
            self.preview_btn.configure(state="disabled")
        self.loading = False

    @staticmethod
    def _replace(widget, value):
        widget.configure(state="normal")
        widget.delete("1.0", "end")
        widget.insert("1.0", value)
        widget.edit_reset()

    def _show(self, index):
        self.current = index
        r = self.data["cues"][index]
        hint = self.pace_notes.get(index, "待确认" if needs_review(r) else "")
        self.line_title.configure(text=f"第 {index+1} 句" + (f"  ·  {hint}" if hint else ""))
        self.actor_box.configure(values=[NARRATOR, UNNAMED] + [k for k in actor_voices(self.data) if k])
        self.speaker.set(r["speaker"] or (UNNAMED if r.get("dialogue") else NARRATOR))
        self.voice.set(VOICE_LABELS[r["voice"]])
        self._replace(self.original, r["source"])
        self.original.configure(state="disabled")
        self._replace(self.words, r["text"])
        self._replace(self.direction, r["instruction"])
        self.pause.set(str(r["pauseMs"]))
        self.gain.set(str(r.get("gainDb", 0)))
        self.seed = r.get("seed")
        self._emotion(r["emotion"], False)

    def _actor(self, _event=None):
        name = self.speaker.get().strip()
        if name == UNNAMED:
            actor = next((r for r in self.data["cues"] if r.get("dialogue") and not r["speaker"]), None)
        else:
            actor = actor_example(self.data, "" if name == NARRATOR else name)
        if actor:
            self.voice.set(VOICE_LABELS[actor["voice"]])
            if self.current is not None:
                old = self.data["cues"][self.current]
                if actor["speaker"] != old["speaker"] or actor.get("dialogue") != old.get("dialogue"):
                    self.seed = actor.get("seed", old.get("seed"))

    def _emotion(self, emotion, change):
        self.emotion = emotion
        for key, btn in self.emotions.items():
            btn.configure(bg=TEAL if key == emotion else SOFT, fg=WHITE if key == emotion else TEAL)
        if change:
            english = self.data["cues"][self.current].get("language") == "English"
            self._replace(self.direction, (ENGLISH_DIRECTIONS if english else DIRECTIONS)[emotion])

    def _retake(self):
        self.seed = secrets.randbits(32)
        self._dirty()
        self.note.configure(text="本句会重新生成，其他台词可继续使用缓存。")

    def _select(self, _event=None):
        ids = self.tree.selection()
        if self.loading or not ids or int(ids[0]) == self.current:
            return
        if self._commit():
            self._show(int(ids[0]))
        elif self.current is not None and self.tree.exists(str(self.current)):
            self.tree.selection_set(str(self.current))

    def _commit(self, confirm=False):
        if self.current is None:
            return True
        name = self.speaker.get().strip()
        old = self.data["cues"][self.current]
        try:
            try:
                pause, gain = int(self.pause.get()), float(self.gain.get())
            except ValueError:
                raise ValueError("请填写整数毫秒和数字增益。") from None
            change = dict(speaker="" if name in (NARRATOR, UNNAMED) else name,
                          text=self.words.get("1.0", "end-1c").strip(), emotion=self.emotion,
                          voice=next(k for k, label_ in VOICE_LABELS.items() if label_ == self.voice.get()),
                          instruction=self.direction.get("1.0", "end-1c").strip(), pauseMs=pause)
            if self.seed is not None:
                change["seed"] = self.seed
            if gain or "gainDb" in old:
                change["gainDb"] = gain
            touched = update_line(self.data, self.current, change, self.whole.get(), confirm, name == NARRATOR)
        except ValueError as exc:
            messagebox.showerror("请检查这句台词", str(exc).replace("第 1 句", f"第 {self.current+1} 句"), parent=self.root)
            return False
        if touched:
            self._dirty()
            for i in touched:
                if self.tree.exists(str(i)):
                    self.tree.item(str(i), **self._values(i))
            self._update_summary()
        return True

    def confirm(self):
        if self._commit(confirm=True):
            self._filter(self.filter)
            if self.filter != "待确认":
                nxt = self.tree.next(str(self.current)) if self.tree.exists(str(self.current)) else ""
                if nxt:
                    self.tree.selection_set(nxt)
                    self.tree.see(nxt)
            self.note.configure(text="已确认。保存脚本副本后可继续编辑。")

    def load(self, path, example=False):
        path = Path(path)
        try:
            data = read_script(path)
        except (OSError, ValueError) as exc:
            messagebox.showerror("无法打开脚本", str(exc), parent=self.root)
            return False
        self.books.close()
        self.set_data(data, path, example=example)
        return True

    def set_data(self, data, path, example=False, book_title=None):
        self.data, self.path, self.current = data, path, None
        self.last_group = None
        self.pace_notes = {}
        self.is_example, self.dirty, self.last_output = example, False, None
        self.root.title("FullReader 配音台")
        self.loading = True
        self.search.set("")
        self.ambience.set(data.get("ambience") == "rain")
        title = "雨停之前  ·  示例" if example else str(data.get("title") or path.stem)
        if book_title:
            title = f"{book_title[:14]}   /   {title[:12]}"
        self.subtitle.configure(text=f"第 {data['chapter']+1} 章   /   {title[:32]}")
        self.loading = False
        self._filter("全部")
        if example and preview_clip(data, 0, FILES):
            self.note.configure(text="选一句试听示例，无需下载模型。也可直接打开电子书。")
        else:
            self.note.configure(text="正在查看示例。可直接打开电子书或单章 JSON 脚本。" if example else "本章已载入，修改朗读文本不会改变书中原文。")

    def _leave(self):
        if self.job:
            messagebox.showinfo("正在配音", "请等待生成结束，或先点击「停止生成」。", parent=self.root)
            return False
        if not self._commit():
            return messagebox.askyesno("放弃当前编辑？", "当前修改无法保存。要放弃未保存的编辑吗？", parent=self.root)
        if self.dirty:
            ans = messagebox.askyesnocancel("保存修改？", "是否先将修改保存为脚本副本？", parent=self.root)
            return bool(self.save()) if ans else ans is not None
        return True

    def close(self):
        if self._leave():
            self.books.close()
            self.root.destroy()

    def open(self):
        if not self._leave():
            return
        name = filedialog.askopenfilename(title="打开电子书或 FullReader 章节脚本", filetypes=[
            ("电子书和章节脚本", "*.txt *.text *.epub *.mobi *.azw3 *.azw *.prc *.pdf *.json"),
            ("电子书", "*.txt *.text *.epub *.mobi *.azw3 *.azw *.prc *.pdf"), ("章节脚本", "*.json")])
        if name:
            if Path(name).suffix.lower() in BOOK_TYPES:
                self.books.open(name)
            else:
                self.load(name)

    def _folder(self):
        return Path.home() if self.is_example else self.path.parent

    def save(self):
        if self.job or not self._commit():
            return False
        name = filedialog.asksaveasfilename(
            title="保存配音脚本副本", defaultextension=".json", initialdir=self._folder(),
            initialfile=self.path.stem.removesuffix("-校对") + "-校对.json", filetypes=[("章节脚本", "*.json")])
        if not name:
            return False
        try:
            save_script(self.data, name)
        except (ValueError, OSError) as exc:
            messagebox.showerror("无法保存", str(exc), parent=self.root)
            return False
        self.path, self.dirty, self.is_example = Path(name), False, False
        self.root.title("FullReader 配音台")
        self.note.configure(text="已保存 " + self.path.name)
        return True

    def render(self, preview):
        if preview and self.current is None:
            return
        if self.job:
            if not preview:
                self.job.stop()
                self.note.configure(text="正在停止，已生成的台词会保留。")
            return
        if not self._commit():
            return
        if preview and os.name == "nt":
            clip = preview_clip(self.data, self.current, FILES)
            if clip:
                self._play(clip, f"正在试听第 {self.current+1} 句的示例录音。修改台词后可用本地模型重录。")
                return
        sample = None if preview else packaged_example(self.data, FILES)
        if not sample and not self.offline.get() and (not find_python() or not cached_model()):
            if not messagebox.askokcancel("首次准备配音引擎",
                    "将下载本地运行环境或语音模型，请预留约 15 GB 可用空间。书中台词在本机处理。", parent=self.root):
                return
        if preview:
            base = Path(os.getenv("LOCALAPPDATA", str(Path.home()))) / "FullReader" / "Studio" / "previews"
            output = base / (self.data["chapterSha256"][:16] + ".frvoice")
        else:
            name = filedialog.asksaveasfilename(title="生成配音包", defaultextension=".frvoice",
                initialdir=self._folder(), initialfile=self.path.stem + ".frvoice",
                filetypes=[("FullReader 配音包", "*.frvoice")])
            if not name:
                return
            output = Path(name)
            if output.with_suffix(".ogg").exists() and not messagebox.askyesno("覆盖试听音频？",
                    "同名 .ogg 试听文件已存在，要用新版本替换吗？", parent=self.root):
                return
            if sample:
                try:
                    save_example(sample, output)
                except (OSError, ValueError) as exc:
                    messagebox.showerror("无法保存示例", str(exc), parent=self.root)
                    return
                self.note.configure(text="示例配音包和 .ogg 试听音频已保存。")
                return
        self.start_render(output, self.current + 1 if preview else None)

    def _play(self, path, message):
        if os.name == "nt":
            import winsound
            try:
                winsound.PlaySound(str(path), winsound.SND_ASYNC | winsound.SND_FILENAME | winsound.SND_NODEFAULT)
                self.note.configure(text=message)
                return
            except RuntimeError:
                pass
        self.note.configure(text=f"试听文件位于 {path}")

    def start_render(self, output, preview=None, cache=None):
        if os.name == "nt":
            import winsound
            winsound.PlaySound(None, 0)
        self.job = RenderJob(self.events)
        for control in self.controls:
            control.configure(state="disabled")
        self.make_btn.configure(text="停止生成")
        self.progress.configure(maximum=1 if preview else len(self.data["cues"]), value=0)
        self.progress.pack(side="right", padx=6)
        self.note.configure(text="正在准备声音…", wraplength=296)
        self.rendered = copy.deepcopy(self.data)
        self.preview_index = preview - 1 if preview else None
        self.checked = {}
        if cache is None:
            base = Path(os.getenv("LOCALAPPDATA", str(Path.home()))) / "FullReader" / "Studio"
            cache = base / "takes" / self.data["chapterSha256"]
        threading.Thread(target=self.job.run, args=(self.rendered, output), daemon=True,
                         kwargs=dict(preview=preview, offline=self.offline.get(), cache=cache)).start()

    def poll(self):
        while not self.events.empty():
            event, value = self.events.get()
            if event == "progress":
                self.note.configure(text=value)
                continue
            if event == "line":
                number, count = value
                self.progress.configure(value=min(number-1, count))
                self.note.configure(text=f"正在配音   {number} / {count}")
                continue
            if event == "pace":
                index, warning = value
                self.checked[index] = warning
                continue
            self.job = None
            for control in self.controls:
                control.configure(state="normal")
            if self.current is None:
                self.preview_btn.configure(state="disabled")
            self.make_btn.configure(text="生成本章配音")
            self.progress.pack_forget()
            self.note.configure(wraplength=408)
            if event in ("preview", "done"):
                if self.preview_index is None:
                    self.pace_notes.clear()
                else:
                    self.pace_notes.pop(self.preview_index, None)
                for i, warning in self.checked.items():
                    if take_key(self.data["cues"][i]) == take_key(self.rendered["cues"][i]):
                        self.pace_notes[i] = warning
                self._update_summary()
                if self.current is not None:
                    hint = self.pace_notes.get(self.current, "待确认" if needs_review(self.data["cues"][self.current]) else "")
                    self.line_title.configure(text=f"第 {self.current+1} 句" + (f"  ·  {hint}" if hint else ""))
            if event == "error":
                self.note.configure(text="未完成。再次生成会复用已录好的台词。")
                messagebox.showerror("生成失败", value, parent=self.root)
            elif event == "cancel":
                self.note.configure(text="已停止。再次生成会复用已录好的台词。")
            elif event == "preview":
                path = value.with_suffix(".preview.wav")
                issue = self.pace_notes.get(self.preview_index)
                self._play(path, f"本句{issue}，可点「换个读法」重新录制。" if issue
                           else "已生成单句试听，修改表演提示或换个读法可重新录制。")
            else:
                self.last_output = value
                self.note.configure(text="配音包已生成，请传到手机，在对应书中选择「导入配音包」。")
                advice = f"\n\n有 {len(self.pace_notes)} 句语速特殊，可点「复听」逐句检查。" if self.pace_notes else ""
                messagebox.showinfo("本章配音完成",
                    f"配音包已保存到\n{value}\n\n同目录的 .ogg 可直接试听。本次使用的是点击生成时的台词。{advice}", parent=self.root)
        self.root.after(120, self.poll)


def main():
    root = tk.Tk()
    if sys.argv[1:] == ["--self-test"]:
        root.withdraw()
        try:
            app = Studio(root)
            root.update()
            assert len(app.tree.get_children()) == 17
            app._filter("对白")
            assert len(app.tree.get_children()) == 7
            assert app._commit() and not app.dirty
            if getattr(sys, "frozen", False):
                import wave
                pack = packaged_example(app.data, FILES)
                assert pack and unpack_example(pack)[1].startswith(b"OggS")
                for i in range(17):
                    with wave.open(str(preview_clip(app.data, i, FILES)), "rb") as stream:
                        assert stream.getframerate() == 24000 and stream.getnframes() > 0
                if find_java():
                    with BookSession(FILES / "examples/rain_scene.txt") as book:
                        assert book.script(0)["chapterSha256"] == app.data["chapterSha256"]
        finally:
            root.destroy()
        return
    Studio(root, sys.argv[1] if len(sys.argv) > 1 else None)
    root.mainloop()


if __name__ == "__main__":
    main()
