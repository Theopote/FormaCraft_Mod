"""Bounded, read-only samples from the Minecraft server. No arbitrary prompt text."""
from typing import Annotated, Literal
from pydantic import BaseModel, Field, model_validator

Height = Annotated[int, Field(ge=-60000000, le=60000000)]
Identifier = Annotated[str, Field(pattern=r"^[a-z0-9_.:/-]{1,128}$")]


class SiteGrid(BaseModel):
    minX: int
    minZ: int
    maxX: int
    maxZ: int
    step: int = Field(ge=1, le=16)
    coverage: float = Field(ge=0, le=1)
    # Offsets from origin Y, measured at the upper boundary of the sampled
    # block. On water this is the water surface, never the solid bed below.
    groundRelY: list[list[Height | None]] = Field(max_length=353)
    surfaceClass: list[str] = Field(max_length=353)
    waterBedRelY: dict[int, Height] = Field(default_factory=dict)
    obstacleTopRelY: dict[int, Height] = Field(default_factory=dict)

    @model_validator(mode="after")
    def validate_columns(self):
        if not (-176 <= self.minX <= self.maxX <= 176 and -176 <= self.minZ <= self.maxZ <= 176):
            raise ValueError("invalid site extents")
        w = 1 + (self.maxX - self.minX) // self.step
        h = 1 + (self.maxZ - self.minZ) // self.step
        if w*h > 16384 or len(self.groundRelY) != h or len(self.surfaceClass) != h:
            raise ValueError("invalid site grid size")
        known = total = 0
        for row, codes in zip(self.groundRelY, self.surfaceClass):
            if len(row) != w or len(codes) != w:
                raise ValueError("ragged site grid")
            for y, code in zip(row, codes):
                if code not in ".~LT#!?R-" or (y is None) != (code in "?-"):
                    raise ValueError("inconsistent site sample")
                total += code != "-"
                known += y is not None
        if abs(known / max(1,total) - self.coverage) > 0.0001:
            raise ValueError("incorrect site coverage")
        for sparse in (self.waterBedRelY,self.obstacleTopRelY):
            if any(i < 0 or i >= w*h for i in sparse):
                raise ValueError("invalid site column index")
        for index, bed in self.waterBedRelY.items():
            r, c = divmod(index, w)
            if self.surfaceClass[r][c] != "~" or bed >= self.groundRelY[r][c]:
                raise ValueError("water bed must be below a water surface")
        for index, top in self.obstacleTopRelY.items():
            r, c = divmod(index, w)
            surface = self.groundRelY[r][c]
            if surface is None or top <= surface:
                raise ValueError("obstacle top must be above a known surface")
        return self


class SiteContext(BaseModel):
    schemaVersion: Literal[1]
    origin: tuple[int,int,int]
    dimension: Identifier
    inner: SiteGrid
    outer: SiteGrid | None = None
    biomes: dict[Identifier, Annotated[int,Field(ge=0,le=16384)]] = Field(default_factory=dict,max_length=512)
    structures: list[tuple[int,int,int,int,int,int]] = Field(default_factory=list,max_length=12)
    snapshotHash: str = Field(pattern=r"^[a-f0-9]{1,16}$")
    warnings: list[Annotated[str,Field(pattern=r"^[A-Z0-9_]{1,40}$")]] = Field(default_factory=list,max_length=12)

    @model_validator(mode="after")
    def check_inner(self):
        if any("-" in row for row in self.inner.surfaceClass):
            raise ValueError("only outer context can skip inner samples")
        return self
