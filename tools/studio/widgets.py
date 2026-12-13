import os
import tkinter as tk

PAPER, WHITE, INK, MUTED = "#f4f2ec", "#fffefa", "#183434", "#516965"
LINE, TEAL, SOFT, AMBER = "#dce3dc", "#175a52", "#deeee8", "#98420f"
FONT = "Microsoft YaHei UI" if os.name == "nt" else "TkDefaultFont"


def label(parent, text="", size=10, color=INK, *, bold=False, **kw):
    return tk.Label(parent, text=text, bg=parent.cget("bg"), fg=color, anchor="w",
                    font=(FONT, size, "bold" if bold else "normal"), **kw)


def button(parent, text, command, primary=False, small=False):
    return tk.Button(parent, text=text, command=command, bd=0, relief="flat", cursor="hand2",
                     font=(FONT, 9 if small else 10, "bold" if primary else "normal"),
                     bg=TEAL if primary else SOFT, fg=WHITE if primary else TEAL,
                     activebackground="#214a44" if primary else "#c7e2d8",
                     activeforeground=WHITE if primary else INK, disabledforeground="#839891",
                     padx=10 if small else 15, pady=5 if small else 8, highlightthickness=0)


def row(parent, gap=8):
    frame = tk.Frame(parent, bg=parent.cget("bg"))
    frame.pack(fill="x", pady=(gap, 0))
    return frame


def field(parent, height):
    return tk.Text(parent, height=height, wrap="char", bg="#fafaf6", fg=INK, bd=0,
                   padx=9, pady=6, highlightthickness=1, highlightbackground=LINE,
                   highlightcolor=TEAL, font=(FONT, 10), undo=True, width=25)


def dialog(parent, title, width, height):
    window = tk.Toplevel(parent, bg=WHITE, padx=22, pady=18)
    window.withdraw()
    window.title(title)
    window.transient(parent)
    left = parent.winfo_rootx() + (parent.winfo_width() - width) // 2
    top = parent.winfo_rooty() + (parent.winfo_height() - height) // 2
    window.geometry(f"{width}x{height}+{max(0, left)}+{max(0, top)}")
    window.minsize(width, height)
    window.deiconify()
    window.grab_set()
    return window
