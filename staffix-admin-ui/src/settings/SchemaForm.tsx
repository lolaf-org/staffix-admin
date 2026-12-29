/*
 * Copyright © 2026 Lolaf.org
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
import { Button, Card, Col, Collapse, ConfigProvider, Flex, Form, Input, InputNumber, Row, Select, Skeleton, Space, Switch, Tag, Tooltip, Typography } from 'antd'
import { DeleteOutlined, PlusOutlined, QuestionCircleOutlined } from '@ant-design/icons'
import { createContext, useContext, type ReactNode } from 'react'
import { DURATION_UNITS, parseDuration } from './duration'
import { CodeValue, DurationEditor, ListEditor, LocalTimeEditor, OrNone, OrPlaceholder, ReferenceEditor, SecretEditor, TimeZoneEditor, UnsetBooleanEditor } from './editors'
import { withUndescribed } from './inferredSchema'
import { isObject, withKey, type JsonObject, type JsonValue } from './json'
import { humanize } from './labels'
import { MapEditor } from './MapEditor'
import { problemOf } from './problems'
import {
  editableProperties,
  emptyOf,
  isCode,
  isStructured,
  itemsOf,
  kindOf,
  referencedType,
  resolve,
  valuesOf,
  type FieldKind,
  type JsonSchema,
  type SchemaOf,
} from './schema'

/**
 * Replaces a field's editor, where the schema cannot say enough about it (what an engine has to choose from).
 */
export type FieldOverride = (props: { value: JsonValue | undefined; onChange: (value: JsonValue | undefined) => void }) => ReactNode

interface Settings {
  /**
   * By the field's path, such as `delegateSettings.instanceId`.
   */
  overrides?: Record<string, FieldOverride>
  /**
   * Paths of the fields and sections shown but not editable, such as the identity of a session the engine fixes.
   */
  readOnly?: string[]
  /**
   * Needed where a setting holds another component.
   */
  schemaOf?: SchemaOf
}

interface Props extends Settings {
  schema: JsonSchema
  value: JsonObject
  onChange: (value: JsonObject) => void
  disabled?: boolean
  /**
   * The section shown first and open, before the general one.
   */
  firstSection?: string
}

const FormSettings = createContext<Required<Settings>>({ overrides: {}, readOnly: [], schemaOf: () => undefined })

/**
 * A form for any document of the schema: every field with its description as a tooltip and its default shown when
 * left unset, which is what the engine then applies.
 */
export function SchemaForm({ schema, value, onChange, disabled, firstSection, overrides = {}, readOnly = [], schemaOf = () => undefined }: Props) {
  const isSection = ([, node]: [string, JsonSchema]) => isStructured(resolve(node, schema), schema)
  const properties = editableProperties(schema)
  const sections = properties.filter(isSection)
  const general = properties.filter((property) => !isSection(property))
  const parent = { path: [], node: schema, root: schema, value, onChange }
  const first = sections.filter(([name]) => name === firstSection)
  const others = sections.filter(([name]) => name !== firstSection)
  return (
    <FormSettings value={{ overrides, readOnly, schemaOf }}>
      <Form layout="vertical" disabled={disabled} requiredMark="optional" component="div">
        <Collapse
          defaultActiveKey={['general', ...first.map(([name]) => name), ...requiredNames(schema)]}
          items={[
            ...first.map((property) => section(property, parent)),
            ...(general.length > 0 ? [{ key: 'general', label: 'General', children: <FieldsGrid {...parent} properties={general} /> }] : []),
            ...others.map((property) => section(property, parent)),
          ]}
        />
      </Form>
    </FormSettings>
  )
}

interface FieldsProps {
  /**
   * The object's names from the document's root, `[]` standing for any item of a list.
   */
  path: string[]
  node: JsonSchema
  root: JsonSchema
  value: JsonObject
  onChange: (value: JsonObject) => void
}

/**
 * An object's fields, those with fields of their own folded below the others.
 */
function Fields(props: FieldsProps) {
  const { node, root } = props
  const isSection = ([, child]: [string, JsonSchema]) => isStructured(resolve(child, root), root)
  const properties = editableProperties(node)
  const sections = properties.filter(isSection)
  return (
    <>
      <FieldsGrid {...props} properties={properties.filter((property) => !isSection(property))} />
      {sections.length > 0 && (
        <Collapse size="small" defaultActiveKey={requiredNames(node)} items={sections.map((property) => section(property, props))} />
      )}
    </>
  )
}

function requiredNames(node: JsonSchema): string[] {
  return node.required ?? []
}

function FieldsGrid({ path, node, root, value, onChange, properties }: FieldsProps & { properties: [string, JsonSchema][] }) {
  const { overrides, readOnly } = useContext(FormSettings)
  return (
    <Row gutter={16}>
      {properties.map(([name, child]) => {
        const fieldPath = [...path, name]
        const key = fieldPath.join('.')
        const editor = { path: fieldPath, node: resolve(child, root), root, value: value[name], required: node.required?.includes(name), onChange: (next: JsonValue | undefined) => onChange(withKey(value, name, next)) }
        return (
          <Col key={name} xs={24} md={12}>
            <ReadOnly when={readOnly.includes(key)}>
              <FieldItem {...editor}>
                {overrides[key]?.(editor) ?? <FieldEditor {...editor} />}
              </FieldItem>
            </ReadOnly>
          </Col>
        )
      })}
    </Row>
  )
}

function section([name, child]: [string, JsonSchema], { path, root, value, onChange }: FieldsProps) {
  const sectionPath = [...path, name]
  const node = resolve(child, root)
  return {
    key: name,
    label: (
      <Space size={4}>
        {humanize(name)}
        <Tooltip title={<Description path={sectionPath} node={node} />}>
          <QuestionCircleOutlined />
        </Tooltip>
      </Space>
    ),
    children: <Section path={sectionPath} node={node} root={root} value={value[name]} onChange={(next) => onChange(withKey(value, name, next))} />,
  }
}

function Section(props: EditorProps) {
  const { overrides, readOnly } = useContext(FormSettings)
  const key = props.path.join('.')
  return <ReadOnly when={readOnly.includes(key)}>{overrides[key]?.(props) ?? <TypedEditor {...props} />}</ReadOnly>
}

function ReadOnly({ when, children }: { when: boolean; children: ReactNode }) {
  return when ? <Form component={false} layout="vertical" requiredMark="optional" disabled>{children}</Form> : <>{children}</>
}

function FieldItem({ path, node, root, required, value, children }: EditorProps & { children: ReactNode }) {
  const { componentDisabled } = ConfigProvider.useConfig()
  const defaultShown = value === undefined && node.default !== undefined && node.default !== ''
  const unavailable = required && !componentDisabled && node['x-staffix-objects']?.length === 0
  const problem = problemOf(node, root, value)
  return (
    <Form.Item
      label={humanize(path[path.length - 1]!)}
      tooltip={<Description path={path} node={node} />}
      required={required}
      validateStatus={problem ? 'error' : undefined}
      help={problem}
      extra={unavailable
        ? <Typography.Text type="warning">Required: these settings cannot be saved until the application provides a {referencedType(node)}</Typography.Text>
        : defaultShown && <>Default: <Tag>{display(node.default)}</Tag></>}
    >
      {children}
    </Form.Item>
  )
}

interface EditorProps {
  /**
   * The field's names from the document's root, `[]` standing for any item of a list.
   */
  path: string[]
  node: JsonSchema
  root: JsonSchema
  value: JsonValue | undefined
  required?: boolean
  onChange: (value: JsonValue | undefined) => void
}

const HOLDING_PLACEHOLDERS_AS_TEXT: FieldKind[] = ['string', 'list', 'map']

function FieldEditor({ unlabelled, ...props }: EditorProps & { unlabelled?: boolean }) {
  const { node, root, value, onChange } = props
  const kind = kindOf(node, root)
  const empty = emptyOf(node)
  const typed = <TypedEditor {...props} value={value ?? undefined} onChange={(next) => onChange(next ?? empty)} />
  const none = node['x-staffix-nullable'] ? null : empty
  const editor = none === undefined ? typed : <OrNone value={value} none={none} onChange={onChange}>{typed}</OrNone>
  return HOLDING_PLACEHOLDERS_AS_TEXT.includes(kind) ? editor : <OrPlaceholder value={value} onChange={onChange} unlabelled={unlabelled}>{editor}</OrPlaceholder>
}

function TypedEditor({ path, node, root, value, required, onChange }: EditorProps) {
  const placeholder = node.default !== undefined ? display(node.default) : undefined
  if (isCode(value)) return <CodeValue value={value} />
  const kind = kindOf(node, root)
  switch (kind) {
    case 'boolean':
      return node.default === undefined
        ? <UnsetBooleanEditor value={value as boolean | undefined} onChange={onChange} />
        : <Switch checked={(value ?? node.default) as boolean} onChange={onChange} />
    case 'enum':
      return (
        <Select
          allowClear
          style={{ width: '100%' }}
          value={value as string | undefined}
          placeholder={placeholder}
          onChange={(next) => onChange(next ?? undefined)}
          options={node.enum!.map((option) => ({ value: option, label: option }))}
        />
      )
    case 'reference':
      return <ReferenceEditor value={value as string | undefined} choices={node['x-staffix-objects']!} type={referencedType(node)} required={required} onChange={onChange} />
    case 'integer':
    case 'number':
      return (
        <InputNumber
          style={{ width: '100%' }}
          precision={kind === 'integer' ? 0 : undefined}
          value={value as number | undefined}
          placeholder={placeholder}
          onChange={(next) => onChange(next ?? undefined)}
        />
      )
    case 'duration':
      return <DurationEditor value={value as string | undefined} defaultValue={node.default as string | undefined} onChange={onChange} />
    case 'localTime':
      return <LocalTimeEditor value={value as string | undefined} placeholder={placeholder} onChange={onChange} />
    case 'timeZone':
      return <TimeZoneEditor value={value as string | undefined} placeholder={placeholder} onChange={onChange} />
    case 'list': {
      const items = itemsOf(node, root)
      const itemKind = kindOf(items, root)
      return (
        <ListEditor
          value={Array.isArray(value) ? value : []}
          onChange={onChange}
          choices={items['x-staffix-objects'] ?? items.enum?.map((name) => ({ name }))}
          objectsType={items['x-staffix-objects'] && referencedType(node)}
          numbers={itemKind === 'integer' || itemKind === 'number'}
        />
      )
    }
    case 'map':
      return <MapOfValues path={path} node={node} root={root} value={value} onChange={onChange} />
    case 'object':
      return <Fields path={path} node={node} root={root} value={isObject(value) ? value : {}} onChange={onChange} />
    case 'component':
      return <ComponentEditor path={path} node={node} root={root} value={value} onChange={onChange} />
    case 'objectList':
      return <ObjectList path={path} node={node} root={root} value={value} onChange={onChange} />
    default:
      return node.writeOnly ? (
        <SecretEditor value={value as string | undefined} onChange={onChange} />
      ) : (
        <Input
          allowClear
          value={value as string | undefined}
          placeholder={placeholder}
          onChange={(event) => onChange(event.target.value === '' ? undefined : event.target.value)}
        />
      )
  }
}

function MapOfValues({ path, node, root, value, onChange }: EditorProps) {
  const values = valuesOf(node, root)
  const structured = isStructured(values, root)
  const text = kindOf(values, root) === 'string' && !values.writeOnly
  const valuePath = [...path, '[]']
  return (
    <MapEditor
      value={isObject(value) ? value : undefined}
      onChange={onChange}
      names={node.propertyNames?.enum}
      structured={structured}
      initial={structured ? {} : text ? '' : null}
      editor={text ? undefined : (entry, change) => {
        if (values.writeOnly) return <SecretEditor removable={false} value={(entry ?? undefined) as string | undefined} onChange={change} />
        const editor = { path: valuePath, node: values, root, value: entry, onChange: change }
        return structured ? <TypedEditor {...editor} /> : <FieldEditor {...editor} unlabelled />
      }}
    />
  )
}

/**
 * The component a setting holds: its type, then the settings of that type.
 */
function ComponentEditor({ path, node, value, onChange }: EditorProps) {
  const { schemaOf } = useContext(FormSettings)
  const component = isObject(value) ? value : {}
  const type = typeof component.type === 'string' ? component.type : undefined
  const { componentDisabled } = ConfigProvider.useConfig()
  const described = type === undefined ? undefined : schemaOf(type)
  const schema = componentDisabled && described !== undefined ? withUndescribed(described ?? {}, component) : described
  return (
    <>
      <Form.Item label="Type" tooltip={node.properties?.type?.description} required>
        <Select
          showSearch
          value={type}
          placeholder="Choose a type"
          onChange={(next: string) => onChange({ type: next, ...(component.instanceId === undefined ? {} : { instanceId: component.instanceId }) })}
          options={node.properties?.type?.enum?.map((option) => ({ value: option, label: option.replace(/Settings$/, '') }))}
        />
      </Form.Item>
      {type !== undefined && schema === undefined && <Skeleton active />}
      {schema === null && <Typography.Text type="secondary">This type does not describe its settings: they cannot be edited here.</Typography.Text>}
      {schema && <Fields path={path} node={schema} root={schema} value={component} onChange={onChange} />}
    </>
  )
}

function ObjectList({ path, node, root, value, onChange }: EditorProps) {
  const items = Array.isArray(value) ? value : []
  const { componentDisabled } = ConfigProvider.useConfig()
  const update = (next: JsonValue[]) => onChange(next.length > 0 ? next : undefined)
  return (
    <Flex vertical gap={12}>
      {items.map((item, i) => (
        <Card
          key={i}
          size="small"
          extra={!componentDisabled && <Button type="text" icon={<DeleteOutlined />} aria-label="Remove" onClick={() => update(items.filter((_, j) => j !== i))} />}
        >
          <TypedEditor path={[...path, '[]']} node={itemsOf(node, root)} root={root} value={item} onChange={(next) => update(items.map((it, j) => (j === i ? next! : it)))} />
        </Card>
      ))}
      {componentDisabled && items.length === 0 && <Typography.Text type="secondary">None</Typography.Text>}
      {!componentDisabled && (
        <Button icon={<PlusOutlined />} onClick={() => update([...items, {}])} style={{ alignSelf: 'flex-start' }}>
          Add
        </Button>
      )}
    </Flex>
  )
}

/**
 * The field's name as files, the API and the audit trail write it, then what it does.
 */
function Description({ path, node }: { path: string[]; node: JsonSchema }) {
  const reference = node['x-staffix-ref'] ?? node.items?.['x-staffix-ref']
  return (
    <Flex vertical gap={4}>
      <code>{path.join('.').replaceAll('.[]', '[]')}</code>
      {node.description && <span style={{ whiteSpace: 'pre-line' }}>{node.description}</span>}
      {reference && <span>The name of a {referencedType(node)} the application provides.</span>}
    </Flex>
  )
}

function display(value: unknown): string {
  if (typeof value === 'string') {
    const duration = parseDuration(value)
    return duration ? `${duration.amount} ${DURATION_UNITS.find((u) => u.value === duration.unit)!.label}` : value
  }
  return typeof value === 'object' ? JSON.stringify(value) : String(value)
}
