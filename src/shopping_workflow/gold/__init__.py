"""Gold serving-store layer.

Gold modules are intentionally not eagerly imported here. In particular,
`python -m shopping_workflow.gold.sync` must not import sync once before
runpy executes it (which causes a RuntimeWarning and can be confusing while
running the sync job). Import submodules explicitly, for example:
`from shopping_workflow.gold.sync import build_load`.
"""

__all__ = []
