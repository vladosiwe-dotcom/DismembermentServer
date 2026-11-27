"""Writes the GameTest arena structure (stone floor, open air above) as a gzipped NBT structure template."""
import gzip, struct, sys

def tag_string(s):
    b = s.encode('utf-8'); return struct.pack('>H', len(b)) + b

def named(tag_id, name, payload):
    return bytes([tag_id]) + tag_string(name) + payload

def compound(items):
    return b''.join(items) + b'\x00'

def int_list(name, values):
    return named(9, name, bytes([3]) + struct.pack('>i', len(values)) + b''.join(struct.pack('>i', v) for v in values))

def list_of_compounds(name, compounds):
    return named(9, name, bytes([10]) + struct.pack('>i', len(compounds)) + b''.join(compounds))

size = (9, 5, 9)
blocks = []
for x in range(size[0]):
    for z in range(size[2]):
        blocks.append(compound([int_list('pos', [x, 0, z]), named(3, 'state', struct.pack('>i', 0))]))
        for y in range(1, size[1]):
            blocks.append(compound([int_list('pos', [x, y, z]), named(3, 'state', struct.pack('>i', 1))]))
palette = [compound([named(8, 'Name', tag_string('minecraft:stone'))]), compound([named(8, 'Name', tag_string('minecraft:air'))])]
root = named(10, '', compound([
    named(3, 'DataVersion', struct.pack('>i', 3955)),
    int_list('size', list(size)),
    list_of_compounds('palette', palette),
    list_of_compounds('blocks', blocks),
    named(9, 'entities', bytes([10]) + struct.pack('>i', 0)),
]))
with gzip.open(sys.argv[1], 'wb') as f:
    f.write(root)
print('structure ok')
