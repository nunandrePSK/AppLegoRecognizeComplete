# App LEGO: completar sets

App Android (Kotlin) para encontrar as peças em falta nos sets LEGO.

1. `tools/` – script que gera `app/src/main/assets/sets.json` a partir dos CSV do [Rebrickable](https://rebrickable.com/downloads/).
2. App v1 – checklist de peças por set.
3. App v2 – câmara: identificar peças numa mesa e marcar as que faltam.

## Gerar os dados

Descarrega `inventories`, `inventory_parts`, `parts`, `colors` e `sets` (.csv.gz) para uma pasta e corre:

```
python tools/build_sets_json.py <pasta_dos_csv>
```

A lista de sets está em `tools/sets.txt`. Minifiguras ainda não entram no inventário.
