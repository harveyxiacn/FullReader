"""Open books and select chapters without doing document work on the UI thread."""

import os
import queue
import threading
import tkinter as tk
from pathlib import Path
from tkinter import filedialog, messagebox, ttk

from books import BookSession, LocalOcr, ScannedDocument, chapter_matches
from widgets import FONT, MUTED, WHITE, button, dialog, label, row


class ChapterPicker:
    def __init__(self, root, book, current=0):
        self.result = None
        self.book = book
        self.current = current
        panel = self.panel = dialog(root, "选择章节", 580, 570)
        label(panel, book.title[:30], 13, bold=True).pack(fill="x")
        tools = row(panel, 12)
        label(tools, "查找章节", 10, MUTED).pack(side="left", padx=(0, 9))
        self.query = tk.StringVar()
        search = ttk.Entry(tools, textvariable=self.query, font=(FONT, 10))
        search.pack(side="left", fill="x", expand=True)
        self.count = label(tools, size=9, color=MUTED)
        self.count.pack(side="right", padx=(10, 0))
        actions = tk.Frame(panel, bg=WHITE)
        actions.pack(side="bottom", fill="x", pady=(12, 0))
        self.ok = button(actions, "打开本章", self.choose, primary=True)
        self.ok.pack(side="right")
        button(actions, "取消", panel.destroy).pack(side="right", padx=10)
        self.note = label(actions, "双击章节或按回车打开", 9, MUTED)
        self.note.pack(side="left")
        content = row(panel, 12)
        content.pack_configure(fill="both", expand=True)
        tree = self.tree = ttk.Treeview(content, columns=("n", "chapter", "count"), show="headings",
                                        height=8, selectmode="browse")
        for key, title, width in (("n", "序号", 64), ("chapter", "章节", 282), ("count", "字符数", 92)):
            tree.heading(key, text=title, anchor="w")
            tree.column(key, width=width, stretch=key == "chapter")
        scroll = ttk.Scrollbar(content, orient="vertical", command=tree.yview)
        tree.configure(yscrollcommand=scroll.set)
        scroll.pack(side="right", fill="y")
        tree.pack(fill="both", expand=True)
        tree.bind("<Double-1>", lambda e: self.choose() if tree.identify_row(e.y) else None)
        panel.bind("<Return>", lambda _: self.choose())
        panel.bind("<Escape>", lambda _: panel.destroy())
        search.bind("<Down>", lambda _: self.tree.focus_set())
        self.query.trace_add("write", lambda *_: self.filter())
        self.filter()
        search.focus_set()

    def filter(self):
        tree = self.tree
        tree.delete(*tree.get_children())
        numbers = list(chapter_matches(self.book.chapters, self.query.get()))
        for i in numbers:
            chapter = self.book.chapters[i]
            tree.insert("", "end", iid=str(i), values=(i+1, chapter["title"], f"{chapter['length']:,}"))
        self.count.configure(text=f"{len(numbers):,} / {len(self.book.chapters):,} 章")
        self.ok.configure(state="normal" if numbers else "disabled")
        self.note.configure(text="双击章节或按回车打开" if numbers else "没有找到匹配的章节")
        if numbers:
            exact = self.query.get().strip()
            chosen = next((i for i in numbers if str(i+1) == exact), None)
            if chosen is None:
                chosen = self.current if self.current in numbers else numbers[0]
            tree.selection_set(str(chosen))
            tree.focus(str(chosen))
            tree.see(str(chosen))

    def choose(self):
        if rows := self.tree.selection():
            self.result = int(rows[0])
            self.panel.destroy()

    def get(self):
        self.panel.wait_window()
        return self.result


def wait_for_book(root, task, message, run):
    """Keep the cancel button, window repainting and keyboard responsive."""
    panel = dialog(root, "FullReader 配音台", 440, 175)
    panel.resizable(False, False)
    info = label(panel, message, 11, bold=True)
    info.pack(fill="x")
    bar = ttk.Progressbar(panel, mode="indeterminate")
    bar.pack(fill="x", pady=16)
    bar.start(15)
    events = queue.Queue()
    final = []
    cancelled = False

    def work():
        try:
            result = run(lambda pos, total: events.put(("progress", (pos, total))))
            events.put(("done", result))
        except Exception as exc:
            events.put(("error", exc))

    def cancel():
        nonlocal cancelled
        cancelled = True
        stop.configure(state="disabled")
        info.configure(text="正在停止…")
        task.close()

    def poll():
        while not events.empty():
            kind, value = events.get_nowait()
            if kind == "progress":
                bar.stop()
                pos, total = value
                bar.configure(mode="determinate", maximum=total, value=pos)
                info.configure(text=f"正在本机识别扫描页    {pos} / {total}")
            else:
                final.append((kind, value))
                bar.stop()
                panel.destroy()
                return
        panel.after(65, poll)

    stop = button(panel, "取消", cancel)
    stop.pack(side="right")
    panel.protocol("WM_DELETE_WINDOW", cancel)
    panel.bind("<Escape>", lambda _: cancel())
    threading.Thread(target=work, daemon=True).start()
    panel.after(65, poll)
    panel.wait_window()
    if not final or cancelled:
        task.close()
        raise InterruptedError()
    kind, value = final[0]
    if kind == "error":
        raise value
    return value


class BookBrowser:
    def __init__(self, editor):
        self.editor = editor
        self.root = editor.root
        self.active = None

    def close(self):
        if self.active:
            self.active.close()
            self.active = None
            self.editor.chapter_btn.pack_forget()

    def open(self, path):
        book = BookSession(path)
        try:
            wait_for_book(self.root, book, "正在读取电子书…", lambda _: book.open())
            self._pick(book)
        except ScannedDocument as exc:
            if os.name == "nt":
                self._ocr(Path(path))
            else:
                messagebox.showerror("扫描版 PDF", str(exc), parent=self.root)
        except InterruptedError:
            pass
        except Exception as exc:
            messagebox.showerror("无法打开电子书", str(exc), parent=self.root)
        finally:
            if self.active is not book:
                book.close()

    def _ocr(self, source):
        if not messagebox.askokcancel("识别扫描版 PDF",
                "这份文件没有可读取的正文。要用 Windows 离线识别中文并另存为 TXT 吗？\n\n"
                "请把保存的 TXT 和配音包一起导入手机。原 PDF 会保留，识别结果需要校对。", parent=self.root):
            return
        target = filedialog.asksaveasfilename(parent=self.root, title="保存可朗读的文本", defaultextension=".txt",
                    initialdir=source.parent, initialfile=source.stem + "-识别.txt", filetypes=[("中文文本", "*.txt")])
        if not target:
            return
        task = LocalOcr(source, target)
        try:
            done, pages = wait_for_book(self.root, task, "正在准备 Windows 离线文字识别…", task.run)
        except InterruptedError:
            return
        except Exception as exc:
            messagebox.showerror("识别未完成", str(exc), parent=self.root)
            return
        self.open(target)
        self.editor.note.configure(text=f"已识别 {done} / {pages} 页。请核对标点和人名，并在手机中导入这份 TXT。")

    def switch(self):
        if not self.active or not self.editor._leave():
            return
        self.active.remember(self.editor.data)
        try:
            self._pick(self.active)
        except InterruptedError:
            pass
        except Exception as exc:
            if not self.active.closed:
                messagebox.showerror("无法打开章节", str(exc), parent=self.root)
        finally:
            if self.active and self.active.closed:
                self.close()

    def _pick(self, book):
        current = self.editor.data["chapter"] if book is self.active else 0
        index = ChapterPicker(self.root, book, current).get() if len(book.chapters) > 1 else 0
        if index is None or (book is self.active and index == current):
            return
        data = wait_for_book(self.root, book, f"正在分析第 {index+1} 章的角色与台词…", lambda _: book.script(index))
        if self.active is not book:
            self.close()
            self.active = book
        if len(book.chapters) > 1:
            self.editor.chapter_btn.pack(side="right", padx=(0, 4))
        filename = f"{book.path.stem[:90]}-第{index+1:04d}章.json"
        self.editor.set_data(data, book.path.with_name(filename), book_title=book.title)
