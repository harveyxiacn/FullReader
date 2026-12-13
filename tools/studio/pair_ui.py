"""Review, correct and accept the suggested cast of a single conversation."""

import tkinter as tk
from tkinter import ttk

from widgets import AMBER, MUTED, TEAL, WHITE, button, dialog, label, row


class PairReview:
    def __init__(self, root, data, plans, selected):
        self.plans, self.rows = plans, data["cues"]
        self.index = next((i for i, p in enumerate(plans)
                           if any(selected in t.indices for t in p.turns)), 0)
        self.result = None
        panel = self.panel = dialog(root, "双人对话校对", 710, 545)
        top = row(panel, 0)
        self.title = label(top, size=13, bold=True)
        self.title.pack(side="left")
        self.next = button(top, "下一段", lambda: self.show(self.index+1), small=True)
        self.next.pack(side="right")
        self.prev = button(top, "上一段", lambda: self.show(self.index-1), small=True)
        self.prev.pack(side="right", padx=6)
        self.hint = label(panel, size=9, color=MUTED)
        self.hint.pack(fill="x", pady=(10, 0))
        actions = tk.Frame(panel, bg=WHITE)
        actions.pack(side="bottom", fill="x", pady=(14, 0))
        self.flip_btn = button(actions, "从此处交换", self.flip)
        self.flip_btn.pack(side="left")
        self.skip_btn = button(actions, "跳过本句", self.skip)
        self.skip_btn.pack(side="left", padx=8)
        self.ok = button(actions, "", self.accept, primary=True)
        self.ok.pack(side="right")
        button(actions, "取消", panel.destroy).pack(side="right", padx=8)
        table = row(panel, 12)
        table.pack_configure(fill="both", expand=True)
        tree = self.tree = ttk.Treeview(table, columns=("n", "status", "who", "text"),
                                        show="headings", selectmode="browse", height=6)
        for key, title, w in (("n", "序号", 64), ("status", "处理", 74), ("who", "说话人", 98), ("text", "对白", 276)):
            tree.heading(key, text=title, anchor="w")
            tree.column(key, width=w, stretch=key == "text")
        tree.tag_configure("changed", foreground=AMBER, background="#fff2df")
        tree.tag_configure("fixed", foreground=TEAL, background="#f1f7f3")
        tree.tag_configure("muted", foreground=MUTED)
        scroll = ttk.Scrollbar(table, orient="vertical", command=tree.yview)
        tree.configure(yscrollcommand=scroll.set)
        scroll.pack(side="right", fill="y")
        tree.pack(fill="both", expand=True)
        tree.bind("<<TreeviewSelect>>", lambda _: self.controls())
        tree.bind("<Double-1>", lambda e: self.skip() if tree.identify_row(e.y) else None)
        panel.bind("<Escape>", lambda _: panel.destroy())
        panel.bind("<Control-Return>", lambda _: self.accept())
        panel.bind("<space>", self.toggle_key)
        panel.bind("<Key-f>", lambda _: self.flip())
        self.show(self.index, selected)

    def show(self, index, selected=None):
        if not 0 <= index < len(self.plans):
            return
        self.index = index
        self.plan = self.plans[index]
        self.prev.configure(state="normal" if index else "disabled")
        self.next.configure(state="normal" if index+1 < len(self.plans) else "disabled")
        names = "  与  ".join(n[:9] for n in self.plan.actors)
        self.title.configure(text=f"{names}    {index+1} / {len(self.plans)}")
        self.hint.configure(text="只修改标为「建议」的对白。按 F 交换到下一个已知角色之前，按空格跳过当前发言。")
        self.tree.delete(*self.tree.get_children())
        target = next((i for i, t in enumerate(self.plan.turns) if selected in t.indices and t.editable), None)
        if target is None:
            target = next(i for i, t in enumerate(self.plan.turns) if t.editable)
        for i in range(len(self.plan.turns)):
            self.tree.insert("", "end", iid=str(i))
            self.paint(i)
        self.tree.selection_set(str(target))
        self.tree.focus(str(target))
        self.tree.see(str(target))
        self.tree.focus_set()
        self.controls()

    def paint(self, i):
        turn = self.plan.turns[i]
        name = turn.fixed or turn.suggested or "未署名"
        state = "保留" if turn.fixed else "跳过"
        tag = "fixed" if turn.fixed else "muted"
        if turn.editable and turn.include:
            state, tag = "建议", "changed"
        text = "".join(self.rows[k]["source"] for k in turn.indices)
        self.tree.item(str(i), values=(turn.indices[0]+1, state, name, text[:160]), tags=(tag,))

    def selected(self):
        ids = self.tree.selection()
        if ids and self.plan.turns[int(ids[0])].editable:
            return int(ids[0])
        return None

    def controls(self):
        i = self.selected()
        state = "normal" if i is not None else "disabled"
        self.flip_btn.configure(state=state)
        self.skip_btn.configure(state=state, text="恢复建议" if i is not None and not self.plan.turns[i].include else "跳过本句")
        self.ok.configure(text=f"应用 {self.plan.count} 次发言", state="normal" if self.plan.count else "disabled")

    def flip(self):
        i = self.selected()
        if i is not None:
            self.plan.flip(i)
            for j in range(i, len(self.plan.turns)):
                if not self.plan.turns[j].editable:
                    break
                self.paint(j)

    def toggle_key(self, _event):
        self.skip()
        return "break"

    def skip(self):
        i = self.selected()
        if i is not None:
            self.plan.turns[i].include = not self.plan.turns[i].include
            self.paint(i)
            self.controls()

    def accept(self):
        if self.plan.count:
            self.result = self.plan
            self.panel.destroy()

    def get(self):
        self.panel.wait_window()
        return self.result
